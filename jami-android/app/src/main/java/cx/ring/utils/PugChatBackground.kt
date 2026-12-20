/*
 *  Pug chat backgrounds.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R

/** The built-in backgrounds shown behind the messages of a chat. The choice is kept on this phone. */
object PugChatBackground {
    private const val PREFS = "pug_chat_background"
    private const val KEY = "background"

    const val EMBER = "ember"
    const val PAWS = "paws"
    const val DUNES = "dunes"
    const val DOTS = "dots"
    const val PLAIN = "plain"

    val all = listOf(EMBER, PAWS, DUNES, DOTS, PLAIN)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun current(context: Context): String =
        prefs(context).getString(KEY, EMBER)?.takeIf { it in all } ?: EMBER

    fun setCurrent(context: Context, id: String) {
        prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context, id: String): String = context.getString(
        when (id) {
            PAWS -> R.string.pug_chat_bg_paws
            DUNES -> R.string.pug_chat_bg_dunes
            DOTS -> R.string.pug_chat_bg_dots
            PLAIN -> R.string.pug_chat_bg_plain
            else -> R.string.pug_chat_bg_ember
        }
    )

    /** The chosen background, drawn for the current dark or light mode. */
    fun drawable(context: Context): Drawable {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        return BackgroundDrawable(current(context), night, context.resources.displayMetrics.density)
    }

    /** Lets the user pick a background; [onPicked] runs after a new one is saved. */
    fun showPicker(context: Context, onPicked: () -> Unit = {}) {
        val labels = all.map { label(context, it) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_chat_bg_title)
            .setSingleChoiceItems(labels, all.indexOf(current(context))) { dialog, which ->
                setCurrent(context, all[which])
                dialog.dismiss()
                onPicked()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private class BackgroundDrawable(
        private val id: String,
        private val night: Boolean,
        private val density: Float,
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val base = Color.parseColor(if (night) "#100F0E" else "#FAF8F5")

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 0f || h <= 0f) return
            canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = base
            canvas.drawRect(0f, 0f, w, h, paint)
            when (id) {
                EMBER -> drawEmber(canvas, w, h)
                PAWS -> drawPaws(canvas, w, h)
                DUNES -> drawDunes(canvas, w, h)
                DOTS -> drawDots(canvas, w, h)
            }
            paint.shader = null
            canvas.restore()
        }

        /** A warm glow rising from the bottom corner. */
        private fun drawEmber(canvas: Canvas, w: Float, h: Float) {
            val colors = if (night) intArrayOf(
                Color.parseColor("#7A4312"), Color.parseColor("#2A1A0E"), base
            ) else intArrayOf(
                Color.parseColor("#F9D7A6"), Color.parseColor("#FBEBD6"), base
            )
            paint.shader = RadialGradient(
                w, h, maxOf(w, h) * 1.05f, colors, floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, paint)
        }

        /** Faint paw prints in staggered rows. */
        private fun drawPaws(canvas: Canvas, w: Float, h: Float) {
            paint.color = if (night) Color.argb(12, 255, 255, 255) else Color.argb(18, 122, 74, 30)
            val stepX = 72f * density
            val stepY = 70f * density
            val scale = 0.8f * density
            var row = 0
            var y = 30f * density
            while (y < h + stepY) {
                var col = 0
                var x = 10f * density + if (row % 2 == 1) stepX / 2 else 0f
                while (x < w + stepX) {
                    canvas.save()
                    canvas.translate(x, y)
                    canvas.rotate(((row * 37 + col * 53) % 50 - 25).toFloat())
                    canvas.scale(scale, scale)
                    canvas.drawOval(-9f, -1.5f, 9f, 13.5f, paint)
                    canvas.drawOval(-13.6f, -9.6f, -6.4f, -0.4f, paint)
                    canvas.drawOval(-7.2f, -15.3f, 0f, -5.7f, paint)
                    canvas.drawOval(0f, -15.3f, 7.2f, -5.7f, paint)
                    canvas.drawOval(6.4f, -9.6f, 13.6f, -0.4f, paint)
                    canvas.restore()
                    x += stepX
                    col++
                }
                y += stepY
                row++
            }
        }

        /** Soft layered waves that get warmer towards the bottom. */
        private fun drawDunes(canvas: Canvas, w: Float, h: Float) {
            val top = Color.parseColor(if (night) "#141210" else "#FBF6EF")
            val bottom = Color.parseColor(if (night) "#1D1711" else "#F6E7D2")
            paint.shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
            val layers = if (night) arrayOf("#1A1612", "#211A13", "#291F14", "#332515", "#3E2B15")
            else arrayOf("#F8EEDF", "#F5E5CF", "#F2DCBE", "#EFD2AB", "#EBC797")
            // The waves were drawn on a 360 x 720 canvas and are stretched to fit.
            val sx = w / 360f
            val sy = h / 720f
            layers.forEachIndexed { i, color ->
                val y = 330f + i * 85f
                path.reset()
                path.moveTo(0f, y * sy)
                path.cubicTo(60f * sx, (y - 50f + i * 6f) * sy, 130f * sx, (y + 40f) * sy, 200f * sx, (y - 10f) * sy)
                path.cubicTo(270f * sx, (y - 60f) * sy, 320f * sx, (y - 40f) * sy, 360f * sx, (y + 10f) * sy)
                path.lineTo(w, h)
                path.lineTo(0f, h)
                path.close()
                paint.color = Color.parseColor(color)
                canvas.drawPath(path, paint)
            }
        }

        /** A fine grid of dots over a slight diagonal shade. */
        private fun drawDots(canvas: Canvas, w: Float, h: Float) {
            val from = Color.parseColor(if (night) "#161412" else "#FAF8F5")
            val to = Color.parseColor(if (night) "#0C0B0A" else "#F0EAE2")
            paint.shader = LinearGradient(0f, 0f, w, h, from, to, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
            paint.color = if (night) Color.argb(26, 255, 255, 255) else Color.argb(33, 58, 42, 26)
            val step = 22f * density
            val radius = 1.1f * density
            var y = step / 2
            while (y < h) {
                var x = step / 2
                while (x < w) {
                    canvas.drawCircle(x, y, radius, paint)
                    x += step
                }
                y += step
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }
}
