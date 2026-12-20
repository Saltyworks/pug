/*
 *  Pug photo privacy.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.Rect
import android.media.ExifInterface
import android.media.FaceDetector
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * Cleans photos before they are sent: removes where and when they were
 * taken and the camera details, and can blur the faces in them.
 */
object PugPhotoScrubber {
    private const val TAG = "PugPhotoScrubber"
    private const val PREFS = "pug_privacy"
    private const val KEY_BLUR_FACES = "blur_faces"
    private val exifTypes = setOf("jpg", "jpeg", "png", "webp")

    /** Tags that can say who, where or when. Orientation and size stay so the photo still shows right. */
    private val privateTags: List<String> by lazy {
        val gps = ExifInterface::class.java.fields
            .filter { it.name.startsWith("TAG_GPS_") && it.type == String::class.java }
            .mapNotNull { runCatching { it.get(null) as String }.getOrNull() }
        gps + listOf(
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE,
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_IMAGE_UNIQUE_ID, ExifInterface.TAG_MAKER_NOTE,
            "CameraOwnerName", "BodySerialNumber", "LensMake", "LensModel", "LensSerialNumber",
            ExifInterface.TAG_XMP,
        )
    }

    fun isBlurFacesEnabled(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_BLUR_FACES, false)

    fun setBlurFacesEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_BLUR_FACES, enabled).apply()
    }

    fun install(context: Context) {
        val app = context.applicationContext
        net.jami.services.ConversationFacade.outgoingFileFilter = { file -> scrub(app, file) }
    }

    fun scrub(context: Context, file: File) {
        val ext = file.extension.lowercase()
        if (ext !in exifTypes) return
        if (isBlurFacesEnabled(context) && blurFaces(file)) return // re-encoded, so no metadata left
        stripMetadata(file)
    }

    private fun stripMetadata(file: File) {
        try {
            val exif = ExifInterface(file.absolutePath)
            for (tag in privateTags) exif.setAttribute(tag, null)
            exif.saveAttributes()
        } catch (e: Exception) {
            Log.w(TAG, "Unable to clean ${file.name}", e)
        }
    }

    /** Pixelates every face found. Returns true when the photo was rewritten. */
    private fun blurFaces(file: File): Boolean {
        try {
            val orientation = runCatching {
                ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 2560 || bounds.outHeight / sample > 2560) sample *= 2
            var bitmap = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                inSampleSize = sample
                inMutable = true
            }) ?: return false
            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (degrees != 0f) {
                bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height,
                    Matrix().apply { postRotate(degrees) }, true).copy(Bitmap.Config.ARGB_8888, true)
            }
            val faces = findFaces(bitmap)
            if (faces.isEmpty()) {
                bitmap.recycle()
                return false
            }
            val canvas = Canvas(bitmap)
            for (r in faces) {
                val area = Rect(r).apply { intersect(0, 0, bitmap.width, bitmap.height) }
                if (area.width() < 2 || area.height() < 2) continue
                val face = Bitmap.createBitmap(bitmap, area.left, area.top, area.width(), area.height())
                val tiny = Bitmap.createScaledBitmap(face, (area.width() / 24).coerceAtLeast(1), (area.height() / 24).coerceAtLeast(1), true)
                val pixelated = Bitmap.createScaledBitmap(tiny, area.width(), area.height(), false)
                canvas.drawBitmap(pixelated, area.left.toFloat(), area.top.toFloat(), null)
                face.recycle(); tiny.recycle(); pixelated.recycle()
            }
            val compress = when (file.extension.lowercase()) {
                "png" -> Bitmap.CompressFormat.PNG
                "webp" -> Bitmap.CompressFormat.WEBP_LOSSY
                else -> Bitmap.CompressFormat.JPEG
            }
            FileOutputStream(file).use { bitmap.compress(compress, 92, it) }
            bitmap.recycle()
            return true
        } catch (e: Throwable) {
            Log.w(TAG, "Unable to blur faces in ${file.name}", e)
            return false
        }
    }

    /** Finds faces with Android's built-in detector, which runs on the phone. */
    private fun findFaces(source: Bitmap): List<Rect> {
        // The detector needs an even width and RGB 565; a smaller copy is faster and good enough.
        val scale = (720f / maxOf(source.width, source.height)).coerceAtMost(1f)
        var w = (source.width * scale).toInt().coerceAtLeast(2)
        if (w % 2 == 1) w--
        val h = (source.height * scale).toInt().coerceAtLeast(2)
        val small = Bitmap.createScaledBitmap(source, w, h, true).copy(Bitmap.Config.RGB_565, false)
        val found = arrayOfNulls<FaceDetector.Face>(16)
        val count = FaceDetector(w, h, found.size).findFaces(small, found)
        small.recycle()
        val mid = PointF()
        return (0 until count).mapNotNull { i ->
            val face = found[i] ?: return@mapNotNull null
            if (face.confidence() < 0.3f) return@mapNotNull null
            face.getMidPoint(mid)
            val eyes = face.eyesDistance() / scale
            val cx = mid.x / scale
            val cy = mid.y / scale
            // The detector gives the point between the eyes: cover the whole head around it.
            Rect((cx - eyes * 1.6f).toInt(), (cy - eyes * 1.9f).toInt(), (cx + eyes * 1.6f).toInt(), (cy + eyes * 2.6f).toInt())
        }
    }
}
