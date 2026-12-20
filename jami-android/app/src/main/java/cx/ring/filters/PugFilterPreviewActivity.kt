/*
 *  Pug filters: try the video call filters on your camera.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.filters

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import cx.ring.R

/**
 * Shows the front camera through the same filters as video calls, to pick a
 * look and a face effect before a call. EXTRA_SHOW_SENT also shows, in a
 * corner, the picture as it is sent (in the camera's own orientation).
 */
class PugFilterPreviewActivity : AppCompatActivity() {
    private val cameraThread = HandlerThread("PugFilterPreview").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var pipeline: PugFilterPipeline? = null
    private var reader: ImageReader? = null
    private lateinit var texture: TextureView
    private lateinit var frame: FrameLayout
    private var sentView: ImageView? = null
    private var resumed = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openWhenReady() else {
            Toast.makeText(this, R.string.pug_filters_camera_needed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        frame = FrameLayout(this)
        texture = TextureView(this)
        frame.addView(texture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP))
        if (intent.getBooleanExtra(EXTRA_SHOW_SENT, false)) {
            sentView = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(0x88000000.toInt()) }
            root.addView(sentView, FrameLayout.LayoutParams(dp(160), dp(120), Gravity.END or Gravity.CENTER_VERTICAL))
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        top.addView(ImageButton(this).apply {
            setImageResource(R.drawable.baseline_close_24)
            setColorFilter(Color.WHITE)
            contentDescription = getString(android.R.string.cancel)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x55000000) }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { finish() }
        })
        top.addView(TextView(this).apply {
            setText(R.string.pug_filters_call_title)
            setTextColor(Color.WHITE)
            textSize = 18f
            setPadding(dp(14), 0, 0, 0)
            setShadowLayer(6f, 0f, 1f, Color.BLACK)
        })
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xDD000000.toInt(), 0x00000000))
        }
        fun heading(text: Int) = TextView(this).apply {
            setText(text)
            textSize = 13f
            setTextColor(0xCCFFFFFF.toInt())
            setPadding(dp(20), dp(6), dp(20), dp(4))
        }
        val sample = PugFilterStrip.samplePicture()
        bottom.addView(heading(R.string.pug_filters_looks))
        bottom.addView(PugFilterStrip.row(this, PugFilters.Look.entries, { getString(it.label) },
            { PugFilters.render(sample, it, PugFilters.Effect.NONE, emptyList()) }, PugFilters.callLook, true) {
            PugFilters.setCallLook(this, it)
        }.view)
        bottom.addView(heading(R.string.pug_filters_effects))
        bottom.addView(PugFilterStrip.row(this, PugFilters.Effect.entries, { getString(it.label) },
            { PugFilterStrip.effectPicture(it) }, PugFilters.callEffect, true) {
            PugFilters.setCallEffect(this, it)
        }.view)
        bottom.addView(TextView(this).apply {
            setText(R.string.pug_filters_preview_hint)
            textSize = 13f
            setTextColor(0xCCFFFFFF.toInt())
            setPadding(dp(20), dp(10), dp(20), 0)
        })
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            top.updatePadding(top = bars.top + dp(8))
            bottom.updatePadding(bottom = bars.bottom + dp(12))
            insets
        }
        setContentView(root)
        androidx.core.view.WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = openWhenReady()
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { closeCamera(); return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.CAMERA)
        else openWhenReady()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        closeCamera()
    }

    override fun onDestroy() {
        super.onDestroy()
        closeCamera()
        cameraThread.quitSafely()
    }

    @SuppressLint("MissingPermission")
    private fun openWhenReady() {
        if (!resumed || pipeline != null || !texture.isAvailable) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(CameraManager::class.java) ?: return
        try {
            val ids = manager.cameraIdList
            val id = ids.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            } ?: ids.firstOrNull() ?: return
            val cc = manager.getCameraCharacteristics(id)
            val map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
            val sizes = map.getOutputSizes(SurfaceTexture::class.java) ?: return
            val size = sizes.filter { it.width >= it.height && it.width <= 1280 }.maxByOrNull { it.width * it.height } ?: sizes[0]
            val sensor = cc.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            val sideways = sensor % 180 != 0
            // Size the preview to the upright picture's shape.
            val screenW = resources.displayMetrics.widthPixels
            val aspect = if (sideways) size.width.toFloat() / size.height else size.height.toFloat() / size.width
            texture.layoutParams = FrameLayout.LayoutParams(screenW, (screenW * aspect).toInt(), Gravity.CENTER)
            val st = texture.surfaceTexture ?: return
            st.setDefaultBufferSize(size.width, size.height)
            val p = PugFilterPipeline.create() ?: return
            val sentSize = Size(640, 480)
            val r = if (sentView != null) ImageReader.newInstance(sentSize.width, sentSize.height, PixelFormat.RGBA_8888, 2).also { rd ->
                rd.setOnImageAvailableListener({ showSent(it) }, cameraHandler)
            } else null
            if (!p.attach(Surface(st), size, r?.surface, sentSize, false)) {
                p.release(); r?.close(); return
            }
            pipeline = p
            reader = r
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera = device
                    val outputs = listOfNotNull(p.previewInput, p.captureInput)
                    @Suppress("DEPRECATION")
                    device.createCaptureSession(outputs, object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            session = s
                            try {
                                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    outputs.forEach { addTarget(it) }
                                }.build()
                                s.setRepeatingRequest(request, null, cameraHandler)
                            } catch (e: Exception) {
                                Log.w(TAG, "Unable to start the camera", e)
                            }
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) { Log.w(TAG, "Camera session failed") }
                    }, cameraHandler)
                }
                override fun onDisconnected(device: CameraDevice) { device.close(); camera = null }
                override fun onError(device: CameraDevice, error: Int) { device.close(); camera = null }
            }, cameraHandler)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open the camera", e)
        }
    }

    private var lastSent = 0L
    private fun showSent(r: ImageReader) {
        val image = r.acquireLatestImage() ?: return
        try {
            val now = System.currentTimeMillis()
            if (now - lastSent < 250) return
            lastSent = now
            val plane = image.planes[0]
            val w = plane.rowStride / plane.pixelStride
            val bmp = Bitmap.createBitmap(w, image.height, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(plane.buffer)
            runOnUiThread { sentView?.setImageBitmap(bmp) }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to show the sent picture", e)
        } finally {
            image.close()
        }
    }

    private fun closeCamera() {
        try { session?.close() } catch (_: Exception) {}
        session = null
        camera?.close()
        camera = null
        pipeline?.release()
        pipeline = null
        reader?.close()
        reader = null
    }

    companion object {
        private const val TAG = "PugFilterPreview"
        const val EXTRA_SHOW_SENT = "show_sent"
    }
}
