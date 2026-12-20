/*
 *  Pug stories: preparing photos and videos before they are sent.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import kotlin.math.max

object StoryMedia {
    private const val TAG = "PugStories"
    const val MAX_VIDEO_MS = 30_000L
    private const val MAX_PHOTO_SIDE = 1440

    /** Background colours of text stories, in Pug's warm palette. */
    val BACKGROUNDS = intArrayOf(
        0xFFB4530A.toInt(), // amber
        0xFF3B2A1E.toInt(), // coffee
        0xFF7A1F2B.toInt(), // wine
        0xFF1F5E4A.toInt(), // pine
        0xFF1D4E6B.toInt(), // deep sea
        0xFF4B2A5E.toInt(), // plum
        0xFF24221F.toInt(), // charcoal
        0xFF8A6A12.toInt(), // mustard
    )

    fun background(index: Int) = BACKGROUNDS[Math.floorMod(index, BACKGROUNDS.size)]

    fun tempFile(context: Context, ext: String): File =
        File(context.cacheDir, "tmp").apply { mkdirs() }.let { File.createTempFile("story_", ext, it) }

    /**
     * Makes a JPEG of at most 1440 pixels on its longest side, turned the
     * right way up, with no location or camera details left in it.
     */
    fun preparePhoto(context: Context, uri: Uri): File {
        val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val longest = max(info.size.width, info.size.height)
                if (longest > MAX_PHOTO_SIDE) {
                    val scale = MAX_PHOTO_SIDE.toFloat() / longest
                    decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            @Suppress("DEPRECATION")
            val full = context.contentResolver.openInputStream(uri).use { android.graphics.BitmapFactory.decodeStream(it) }
                ?: throw IllegalArgumentException("Unreadable image")
            val longest = max(full.width, full.height)
            if (longest > MAX_PHOTO_SIDE) {
                val scale = MAX_PHOTO_SIDE.toFloat() / longest
                Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true)
            } else full
        }
        val out = tempFile(context, ".jpg")
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
        return out
    }

    /**
     * Re-encodes a video to 720p H.264 at about 2 Mbit/s and keeps its first
     * 30 seconds, so that it stays small enough to send phone to phone.
     * Must be called on the main thread; [done] gets the file, or null.
     */
    @OptIn(UnstableApi::class)
    fun prepareVideo(context: Context, uri: Uri, done: (File?) -> Unit): Transformer {
        val out = tempFile(context, ".mp4")
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(
                DefaultEncoderFactory.Builder(context.applicationContext)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(2_000_000).build())
                    .build()
            )
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    done(out)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    Log.e(TAG, "Unable to prepare video", exportException)
                    out.delete()
                    done(null)
                }
            })
            .build()
        val item = MediaItem.Builder()
            .setUri(uri)
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(MAX_VIDEO_MS).build())
            .build()
        val edited = EditedMediaItem.Builder(item)
            .setEffects(Effects(listOf(), listOf(Presentation.createForShortSide(720))))
            .build()
        transformer.start(edited, out.absolutePath)
        return transformer
    }
}
