/*
 *  Pug filters: colour looks and face effects for photos and video calls.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.filters

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.StringRes
import cx.ring.R

/**
 * Everything runs on the phone: the colour looks are colour matrices, and the
 * face effects are drawn stickers placed with Android's built-in face finder.
 */
object PugFilters {
    private const val PREFS = "pug_filters"
    private const val KEY_CALL_LOOK = "call_look"
    private const val KEY_CALL_EFFECT = "call_effect"

    enum class Look(
        @StringRes val label: Int,
        private val saturation: Float = 1f,
        private val contrast: Float = 1f,
        private val mul: FloatArray = floatArrayOf(1f, 1f, 1f),
        private val add: FloatArray = floatArrayOf(0f, 0f, 0f),
        val vignette: Float = 0f,
    ) {
        NONE(R.string.pug_filter_none),
        HONEY(R.string.pug_look_honey, 1.12f, 1.05f, floatArrayOf(1.08f, 1.0f, 0.86f), floatArrayOf(12f, 5f, -4f), 0.25f),
        FROST(R.string.pug_look_frost, 0.88f, 1.02f, floatArrayOf(0.9f, 1.0f, 1.1f), floatArrayOf(-6f, 6f, 18f), 0.15f),
        NOIR(R.string.pug_look_noir, 0f, 1.3f, vignette = 0.45f),
        VINTAGE(R.string.pug_look_vintage, 0f, 0.9f, floatArrayOf(1.0f, 0.88f, 0.68f), floatArrayOf(34f, 18f, 2f), 0.35f),
        PUNCH(R.string.pug_look_punch, 1.55f, 1.15f, vignette = 0.1f),
        FADED(R.string.pug_look_faded, 0.7f, 0.8f, add = floatArrayOf(18f, 18f, 24f)),
        ROSE(R.string.pug_look_rose, 1.05f, 1.0f, floatArrayOf(1.08f, 0.95f, 1.02f), floatArrayOf(18f, 0f, 12f), 0.15f),
        CINEMA(R.string.pug_look_cinema, 1.15f, 1.12f, floatArrayOf(1.06f, 1.0f, 0.92f), floatArrayOf(0f, 6f, 14f), 0.3f),
        DUSK(R.string.pug_look_dusk, 0.85f, 1.08f, floatArrayOf(0.95f, 0.85f, 1.12f), floatArrayOf(14f, -4f, 22f), 0.4f);

        /** Android's 4x5 colour matrix, row by row, offsets in 0..255. */
        val matrix: FloatArray by lazy {
            val m = ColorMatrix().apply { setSaturation(saturation) }
            val c = contrast
            val t = 128f * (1f - c)
            m.postConcat(ColorMatrix(floatArrayOf(
                c * mul[0], 0f, 0f, 0f, t * mul[0] + add[0],
                0f, c * mul[1], 0f, 0f, t * mul[1] + add[1],
                0f, 0f, c * mul[2], 0f, t * mul[2] + add[2],
                0f, 0f, 0f, 1f, 0f)))
            m.array.copyOf()
        }
    }

    enum class Effect(@StringRes val label: Int) {
        NONE(R.string.pug_filter_none),
        PUG(R.string.pug_effect_pug),
        KITTY(R.string.pug_effect_kitty),
        BUNNY(R.string.pug_effect_bunny),
        SHADES(R.string.pug_effect_shades),
        CROWN(R.string.pug_effect_crown),
        PARTY(R.string.pug_effect_party),
        MOUSTACHE(R.string.pug_effect_moustache),
        HEARTS(R.string.pug_effect_hearts),
        MASK(R.string.pug_effect_mask),
    }

    /** A face found in a picture: the point between the eyes and the distance between them, in pixels. */
    data class Face(val x: Float, val y: Float, val eyes: Float)

    @Volatile var callLook: Look = Look.NONE
        private set
    @Volatile var callEffect: Effect = Effect.NONE
        private set

    fun init(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        callLook = runCatching { Look.valueOf(p.getString(KEY_CALL_LOOK, null) ?: "NONE") }.getOrDefault(Look.NONE)
        callEffect = runCatching { Effect.valueOf(p.getString(KEY_CALL_EFFECT, null) ?: "NONE") }.getOrDefault(Effect.NONE)
    }

    fun setCallLook(context: Context, look: Look) {
        callLook = look
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CALL_LOOK, look.name).apply()
    }

    fun setCallEffect(context: Context, effect: Effect) {
        callEffect = effect
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CALL_EFFECT, effect.name).apply()
    }

    /** "Honey, Pug" or "None", for settings. */
    fun callSummary(context: Context): String {
        val parts = listOfNotNull(callLook.takeIf { it != Look.NONE }, callEffect.takeIf { it != Effect.NONE })
            .map { context.getString(if (it is Look) it.label else (it as Effect).label) }
        return if (parts.isEmpty()) context.getString(R.string.pug_filter_none) else parts.joinToString(", ")
    }

    // Sticker frame: 4 eye distances wide and 5.6 high; the point between the eyes
    // sits 2 eye distances from the left and 3.4 from the top.
    const val FRAME_W = 4f
    const val FRAME_H = 5.6f
    const val FRAME_X = 2f
    const val FRAME_Y = 3.4f

    /** Where an effect's sticker goes for a face, in the same pixels as the face. */
    fun stickerRect(face: Face): RectF = RectF(
        face.x - FRAME_X * face.eyes, face.y - FRAME_Y * face.eyes,
        face.x + (FRAME_W - FRAME_X) * face.eyes, face.y + (FRAME_H - FRAME_Y) * face.eyes)

    /** Draws a look, and an effect on each face, over a photo. Returns a new bitmap. */
    fun render(source: Bitmap, look: Look, effect: Effect, faces: List<Face>, sticker: Bitmap? = null): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (look != Look.NONE) paint.colorFilter = ColorMatrixColorFilter(look.matrix)
        canvas.drawBitmap(source, 0f, 0f, paint)
        if (look.vignette > 0f) {
            val w = out.width.toFloat()
            val h = out.height.toFloat()
            val r = kotlin.math.hypot(w, h) / 2f
            val dark = Color.argb((look.vignette * 255).toInt().coerceIn(0, 255), 0, 0, 0)
            canvas.drawRect(0f, 0f, w, h, Paint().apply {
                shader = RadialGradient(w / 2f, h / 2f, r, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, dark),
                    floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            })
        }
        if (effect != Effect.NONE && faces.isNotEmpty()) {
            val art = sticker ?: PugStickers.draw(effect, 2f)
            for (face in faces) canvas.drawBitmap(art, null, stickerRect(face), paint.apply { colorFilter = null })
            if (sticker == null) art.recycle()
        }
        return out
    }
}
