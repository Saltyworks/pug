/*
 *  Pug filters: live filters on the camera in video calls.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.filters

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sits between the camera and its two outputs (the preview on screen and the
 * video sent in the call). The camera draws into [previewInput] and
 * [captureInput]; each frame is drawn again with the chosen look and face
 * effect into the real outputs, on the phone's graphics chip.
 *
 * The preview is drawn upright, as the camera would show it. The sent video
 * keeps the camera's own orientation, so the rotation sent with it stays right.
 */
class PugFilterPipeline private constructor() {
    private val thread = HandlerThread("PugFilters").apply { start() }
    private val handler = Handler(thread.looper)
    private val faceWorker = Executors.newSingleThreadExecutor()
    private val released = AtomicBoolean(false)

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE

    private var cameraProgram = 0
    private var stickerProgram = 0

    private class Input(val texture: Int, val surfaceTexture: SurfaceTexture, val surface: Surface, val size: Size) {
        val matrix = FloatArray(16)
    }
    private class Output(val target: Surface, var egl: EGLSurface, val owned: Boolean)

    private var preview: Input? = null
    private var capture: Input? = null
    private var previewOut: Output? = null
    private var captureOut: Output? = null

    val previewInput: Surface? get() = preview?.surface
    val captureInput: Surface? get() = capture?.surface

    // Sticker texture for the current effect.
    private var stickerTexture = 0
    private var stickerEffect = PugFilters.Effect.NONE

    // Face finding on small copies of the preview.
    private var faceFbo = 0
    private var faceFboTexture = 0
    private var faceW = 0
    private var faceH = 0
    private var faceBuffer: ByteBuffer? = null
    private var lastFaceRead = 0L
    @Volatile private var findingFaces = false
    /** Faces in the upright picture, as fractions of its width and height (eyes as a fraction of the width). */
    @Volatile private var faces: List<PugFilters.Face> = emptyList()
    @Volatile private var facesTime = 0L
    private var uprightAspect = 1f // width / height of the upright picture

    private val quad: FloatBuffer = floatBuffer(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val quadFlipped: FloatBuffer = floatBuffer(-1f, 1f, 1f, 1f, -1f, -1f, 1f, -1f)
    private val quadTex: FloatBuffer = floatBuffer(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    private val stickerPos: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val stickerTex: FloatBuffer = floatBuffer(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    /** Draws the camera picture as it is in memory (its own orientation). */
    private val flipY = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
    private val noLook = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val noOffset = FloatArray(4)

    private fun runOnGl(timeoutMs: Long = 2000, block: () -> Unit): Boolean {
        if (Thread.currentThread() === thread) { block(); return true }
        val done = CountDownLatch(1)
        var ok = false
        handler.post {
            try { block(); ok = true } catch (e: Throwable) { Log.e(TAG, "Filter step failed", e) } finally { done.countDown() }
        }
        return done.await(timeoutMs, TimeUnit.MILLISECONDS) && ok
    }

    private fun initEgl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "No EGL display" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }
        config = chooseConfig(true) ?: chooseConfig(false) ?: error("No EGL config")
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)) { "eglMakeCurrent failed" }
        cameraProgram = program(CAMERA_VERTEX, CAMERA_FRAGMENT)
        stickerProgram = program(STICKER_VERTEX, STICKER_FRAGMENT)
    }

    private fun chooseConfig(recordable: Boolean): EGLConfig? {
        val attrs = mutableListOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT)
        if (recordable) attrs += listOf(EGL_RECORDABLE_ANDROID, 1)
        attrs += EGL14.EGL_NONE
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attrs.toIntArray(), 0, configs, 0, 1, count, 0) || count[0] == 0) return null
        return configs[0]
    }

    private fun newInput(size: Size, onFrame: () -> Unit): Input {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val st = SurfaceTexture(tex[0])
        st.setDefaultBufferSize(size.width, size.height)
        st.setOnFrameAvailableListener({ if (!released.get()) onFrame() }, handler)
        return Input(tex[0], st, Surface(st), size)
    }

    private fun newOutput(target: Surface, owned: Boolean): Output {
        val egl = EGL14.eglCreateWindowSurface(display, config, target, intArrayOf(EGL14.EGL_NONE), 0)
        check(egl != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed" }
        return Output(target, egl, owned)
    }

    /**
     * Connects the real outputs. Returns false if they can't be drawn to; the
     * caller then gives the camera the real outputs directly.
     */
    fun attach(previewTarget: Surface, previewSize: Size, captureTarget: Surface?, captureSize: Size, ownsCapture: Boolean): Boolean =
        runOnGl {
            try {
                previewOut = newOutput(previewTarget, true)
                preview = newInput(previewSize) { drawPreview() }
                if (captureTarget != null) {
                    captureOut = newOutput(captureTarget, ownsCapture)
                    capture = newInput(captureSize) { drawCapture() }
                }
            } catch (e: Throwable) {
                // Leave the real outputs to the caller, which uses them directly.
                for (out in listOfNotNull(previewOut, captureOut)) EGL14.eglDestroySurface(display, out.egl)
                previewOut = null
                captureOut = null
                throw e
            }
        }

    private fun surfaceSize(egl: EGLSurface): Pair<Int, Int> {
        val v = IntArray(1)
        EGL14.eglQuerySurface(display, egl, EGL14.EGL_WIDTH, v, 0)
        val w = v[0]
        EGL14.eglQuerySurface(display, egl, EGL14.EGL_HEIGHT, v, 0)
        return w to v[0]
    }

    private fun drawPreview() {
        val input = preview ?: return
        val out = previewOut ?: return
        try {
            if (!EGL14.eglMakeCurrent(display, out.egl, out.egl, context)) {
                // The output is gone: still take the frame so the camera keeps going.
                if (EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)) input.surfaceTexture.updateTexImage()
                return
            }
            input.surfaceTexture.updateTexImage()
            input.surfaceTexture.getTransformMatrix(input.matrix)
            val rotated = kotlin.math.abs(input.matrix[1]) > kotlin.math.abs(input.matrix[0])
            uprightAspect = if (rotated) input.size.height.toFloat() / input.size.width
                            else input.size.width.toFloat() / input.size.height
            val (w, h) = surfaceSize(out.egl)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, w, h)
            val look = PugFilters.callLook
            drawCamera(input, input.matrix, quad, look)
            val effect = PugFilters.callEffect
            if (effect != PugFilters.Effect.NONE) {
                drawStickers(effect, null)
                maybeFindFaces(input)
            } else if (faces.isNotEmpty()) {
                faces = emptyList()
            }
            EGL14.eglSwapBuffers(display, out.egl)
        } catch (e: Exception) {
            Log.w(TAG, "Preview frame failed", e)
        }
    }

    private fun drawCapture() {
        val input = capture ?: return
        val out = captureOut ?: return
        try {
            if (!EGL14.eglMakeCurrent(display, out.egl, out.egl, context)) {
                // The output is gone: still take the frame so the camera keeps going.
                if (EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)) input.surfaceTexture.updateTexImage()
                return
            }
            input.surfaceTexture.updateTexImage()
            input.surfaceTexture.getTransformMatrix(input.matrix)
            val (w, h) = surfaceSize(out.egl)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, w, h)
            drawCamera(input, flipY, quad, PugFilters.callLook)
            val effect = PugFilters.callEffect
            if (effect != PugFilters.Effect.NONE) drawStickers(effect, input.matrix)
            EGLExt.eglPresentationTimeANDROID(display, out.egl, input.surfaceTexture.timestamp)
            EGL14.eglSwapBuffers(display, out.egl)
        } catch (e: Exception) {
            Log.w(TAG, "Video frame failed", e)
        }
    }

    private fun drawCamera(input: Input, texMatrix: FloatArray, positions: FloatBuffer, look: PugFilters.Look) {
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(cameraProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, input.texture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(cameraProgram, "uTex"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(cameraProgram, "uTexMatrix"), 1, false, texMatrix, 0)
        val (color, offset) = if (look == PugFilters.Look.NONE) noLook to noOffset else glLook(look)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(cameraProgram, "uColor"), 1, false, color, 0)
        GLES20.glUniform4fv(GLES20.glGetUniformLocation(cameraProgram, "uOffset"), 1, offset, 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(cameraProgram, "uVignette"), look.vignette)
        drawQuad(cameraProgram, positions, quadTex)
    }

    private val lookCache = HashMap<PugFilters.Look, Pair<FloatArray, FloatArray>>()
    private fun glLook(look: PugFilters.Look) = lookCache.getOrPut(look) {
        val cm = look.matrix
        val m = FloatArray(16)
        for (row in 0..3) for (col in 0..3) m[col * 4 + row] = cm[row * 5 + col]
        m to FloatArray(4) { cm[it * 5 + 4] / 255f }
    }

    private fun drawQuad(program: Int, positions: FloatBuffer, tex: FloatBuffer) {
        val aPos = GLES20.glGetAttribLocation(program, "aPos")
        val aTex = GLES20.glGetAttribLocation(program, "aTex")
        positions.position(0); tex.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, positions)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, tex)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
    }

    private fun bindSticker(effect: PugFilters.Effect) {
        if (stickerTexture != 0 && stickerEffect == effect) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stickerTexture)
            return
        }
        if (stickerTexture == 0) {
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            stickerTexture = t[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, stickerTexture)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val bmp: Bitmap = PugStickers.draw(effect, 1.25f)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        stickerEffect = effect
    }

    /**
     * Draws the effect on each face. With [toCamera] null the output is the
     * upright picture; otherwise it is the camera's own orientation and
     * [toCamera] is that frame's transform.
     */
    private fun drawStickers(effect: PugFilters.Effect, toCamera: FloatArray?) {
        val found = faces
        if (found.isEmpty() || System.currentTimeMillis() - facesTime > FACE_HOLD_MS) return
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(stickerProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        bindSticker(effect)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(stickerProgram, "uTex"), 0)
        val v = FloatArray(4)
        val r = FloatArray(4)
        for (face in found) {
            // Corners in the upright picture, as fractions with y going down.
            val left = face.x - PugFilters.FRAME_X * face.eyes
            val right = face.x + (PugFilters.FRAME_W - PugFilters.FRAME_X) * face.eyes
            val eyesY = face.eyes * uprightAspect
            val top = face.y - PugFilters.FRAME_Y * eyesY
            val bottom = face.y + (PugFilters.FRAME_H - PugFilters.FRAME_Y) * eyesY
            // Order matches stickerTex: top-left, top-right, bottom-left, bottom-right of the sticker.
            val corners = floatArrayOf(left, top, right, top, left, bottom, right, bottom)
            stickerPos.position(0)
            for (i in 0 until 4) {
                var x = corners[i * 2]
                var y = 1f - corners[i * 2 + 1] // to GL, y going up
                if (toCamera != null) {
                    v[0] = x; v[1] = y; v[2] = 0f; v[3] = 1f
                    Matrix.multiplyMV(r, 0, toCamera, 0, v, 0)
                    x = r[0]; y = 1f - r[1]
                }
                stickerPos.put(x * 2f - 1f).put(y * 2f - 1f)
            }
            drawQuad(stickerProgram, stickerPos, stickerTex)
        }
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun maybeFindFaces(input: Input) {
        val now = System.currentTimeMillis()
        if (findingFaces || now - lastFaceRead < FACE_INTERVAL_MS) return
        lastFaceRead = now
        val w = FACE_WIDTH
        var h = (w / uprightAspect).toInt().coerceIn(2, 1024)
        if (h % 2 == 1) h++
        if (faceFbo == 0 || faceW != w || faceH != h) {
            if (faceFbo != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(faceFbo), 0)
                GLES20.glDeleteTextures(1, intArrayOf(faceFboTexture), 0)
            }
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            faceFboTexture = t[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, faceFboTexture)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            val f = IntArray(1)
            GLES20.glGenFramebuffers(1, f, 0)
            faceFbo = f[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, faceFbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, faceFboTexture, 0)
            faceW = w; faceH = h
            faceBuffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, faceFbo)
        GLES20.glViewport(0, 0, w, h)
        // Flipped so the rows read back top first, like a bitmap.
        drawCamera(input, input.matrix, quadFlipped, PugFilters.Look.NONE)
        val buffer = faceBuffer ?: return
        buffer.position(0)
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        val copy = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        buffer.position(0)
        copy.copyPixelsFromBuffer(buffer)
        findingFaces = true
        faceWorker.execute {
            try {
                val small = copy.copy(Bitmap.Config.RGB_565, false)
                copy.recycle()
                val found = PugFaceFinder.findIn565(small, 3)
                small.recycle()
                val now2 = System.currentTimeMillis()
                if (found.isNotEmpty()) {
                    val fresh = found.map { PugFilters.Face(it.x / w, it.y / h, it.eyes / w) }
                    val old = faces
                    // Smooth the movement a little when the same face moved a bit.
                    faces = fresh.map { f ->
                        val prev = old.minByOrNull { (it.x - f.x) * (it.x - f.x) + (it.y - f.y) * (it.y - f.y) }
                        if (prev != null && kotlin.math.abs(prev.x - f.x) < f.eyes && kotlin.math.abs(prev.y - f.y) < f.eyes)
                            PugFilters.Face(prev.x + (f.x - prev.x) * 0.6f, prev.y + (f.y - prev.y) * 0.6f, prev.eyes + (f.eyes - prev.eyes) * 0.5f)
                        else f
                    }
                    facesTime = now2
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Face finding failed", e)
            } finally {
                findingFaces = false
            }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        runOnGl(1000) {
            preview?.let { it.surfaceTexture.setOnFrameAvailableListener(null); it.surface.release(); it.surfaceTexture.release() }
            capture?.let { it.surfaceTexture.setOnFrameAvailableListener(null); it.surface.release(); it.surfaceTexture.release() }
            preview = null; capture = null
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                for (out in listOfNotNull(previewOut, captureOut)) {
                    EGL14.eglDestroySurface(display, out.egl)
                    if (out.owned) out.target.release()
                }
                if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
                EGL14.eglTerminate(display)
            }
            previewOut = null; captureOut = null
            display = EGL14.EGL_NO_DISPLAY
            context = EGL14.EGL_NO_CONTEXT
        }
        faceWorker.shutdown()
        thread.quitSafely()
    }

    companion object {
        private const val TAG = "PugFilterPipeline"
        private const val EGL_RECORDABLE_ANDROID = 0x3142
        private const val FACE_INTERVAL_MS = 120L
        private const val FACE_HOLD_MS = 700L
        private const val FACE_WIDTH = 240

        /** Sets up the graphics for the filters, or returns null when the phone can't. */
        fun create(): PugFilterPipeline? {
            val p = PugFilterPipeline()
            val ok = p.runOnGl { p.initEgl() }
            if (!ok) {
                p.release()
                return null
            }
            return p
        }

        private fun floatBuffer(vararg v: Float): FloatBuffer =
            ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(v); position(0) }

        private fun shader(type: Int, source: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, source)
            GLES20.glCompileShader(s)
            val status = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, status, 0)
            check(status[0] != 0) { "Shader: " + GLES20.glGetShaderInfoLog(s) }
            return s
        }

        private fun program(vertex: String, fragment: String): Int {
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vertex))
            GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fragment))
            GLES20.glLinkProgram(p)
            val status = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
            check(status[0] != 0) { "Program: " + GLES20.glGetProgramInfoLog(p) }
            return p
        }

        private const val CAMERA_VERTEX = """
attribute vec4 aPos;
attribute vec4 aTex;
uniform mat4 uTexMatrix;
varying vec2 vTex;
varying vec2 vQ;
void main() {
    gl_Position = aPos;
    vTex = (uTexMatrix * aTex).xy;
    vQ = aTex.xy;
}
"""
        private const val CAMERA_FRAGMENT = """
#extension GL_OES_EGL_image_external : require
precision mediump float;
uniform samplerExternalOES uTex;
uniform mat4 uColor;
uniform vec4 uOffset;
uniform float uVignette;
varying vec2 vTex;
varying vec2 vQ;
void main() {
    vec4 c = texture2D(uTex, vTex);
    vec4 o = clamp(uColor * vec4(c.rgb, 1.0) + uOffset, 0.0, 1.0);
    float d = length(vQ - 0.5) * 1.4142;
    o.rgb *= 1.0 - uVignette * smoothstep(0.45, 1.0, d);
    gl_FragColor = vec4(o.rgb, 1.0);
}
"""
        private const val STICKER_VERTEX = """
attribute vec4 aPos;
attribute vec2 aTex;
varying vec2 vTex;
void main() {
    gl_Position = aPos;
    vTex = aTex;
}
"""
        private const val STICKER_FRAGMENT = """
precision mediump float;
uniform sampler2D uTex;
varying vec2 vTex;
void main() {
    gl_FragColor = texture2D(uTex, vTex);
}
"""
    }
}
