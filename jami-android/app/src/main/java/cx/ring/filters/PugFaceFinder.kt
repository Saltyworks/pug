/*
 *  Pug filters: finding faces with Android's built-in face finder.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.filters

import android.graphics.Bitmap
import android.graphics.PointF
import android.media.FaceDetector

/** Runs on the phone, with no download and no service. Faces must be upright. */
object PugFaceFinder {
    /** Finds faces in [source], working on a copy at most [maxSide] pixels wide or high. */
    fun find(source: Bitmap, maxSide: Int = 720, maxFaces: Int = 8): List<PugFilters.Face> {
        val scale = (maxSide.toFloat() / maxOf(source.width, source.height)).coerceAtMost(1f)
        var w = (source.width * scale).toInt().coerceAtLeast(2)
        if (w % 2 == 1) w--
        val h = (source.height * scale).toInt().coerceAtLeast(2)
        val scaled = if (w == source.width && h == source.height) source else Bitmap.createScaledBitmap(source, w, h, true)
        val small = if (scaled.config == Bitmap.Config.RGB_565) scaled else scaled.copy(Bitmap.Config.RGB_565, false)
        if (scaled !== source && scaled !== small) scaled.recycle()
        try {
            return findIn565(small, maxFaces).map { PugFilters.Face(it.x / scale, it.y / scale, it.eyes / scale) }
        } finally {
            if (small !== source) small.recycle()
        }
    }

    /** [bitmap] must be RGB 565 with an even width. */
    fun findIn565(bitmap: Bitmap, maxFaces: Int = 4): List<PugFilters.Face> {
        val found = arrayOfNulls<FaceDetector.Face>(maxFaces)
        val count = try {
            FaceDetector(bitmap.width, bitmap.height, maxFaces).findFaces(bitmap, found)
        } catch (e: Exception) {
            0
        }
        val mid = PointF()
        return (0 until count).mapNotNull { i ->
            val face = found[i] ?: return@mapNotNull null
            if (face.confidence() < 0.3f) return@mapNotNull null
            face.getMidPoint(mid)
            PugFilters.Face(mid.x, mid.y, face.eyesDistance())
        }
    }
}
