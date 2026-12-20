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

    // Holiday backgrounds are not in the picker; PugHoliday turns them on.
    private const val HOLIDAY_CHRISTMAS = "holiday_christmas"
    private const val HOLIDAY_NEW_YEAR = "holiday_new_year"
    private const val HOLIDAY_HALLOWEEN = "holiday_halloween"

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
        // A holiday brings its own background while it lasts.
        val id = when (PugHoliday.current(context)) {
            PugHoliday.Holiday.CHRISTMAS -> HOLIDAY_CHRISTMAS
            PugHoliday.Holiday.NEW_YEAR -> HOLIDAY_NEW_YEAR
            PugHoliday.Holiday.HALLOWEEN -> HOLIDAY_HALLOWEEN
            PugHoliday.Holiday.NONE -> current(context)
        }
        return BackgroundDrawable(id, night, context.resources.displayMetrics.density)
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
                HOLIDAY_CHRISTMAS -> drawChristmas(canvas, w, h)
                HOLIDAY_NEW_YEAR -> drawNewYear(canvas, w, h)
                HOLIDAY_HALLOWEEN -> drawHalloween(canvas, w, h)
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

        /** Calls [draw] at staggered spots that stay the same every time, with a steady pseudo-random number. */
        private inline fun scatter(w: Float, h: Float, stepDp: Float, draw: (x: Float, y: Float, n: Int) -> Unit) {
            val step = stepDp * density
            var row = 0
            var y = step * 0.4f
            while (y < h + step) {
                var col = 0
                var x = step * 0.3f + if (row % 2 == 1) step / 2 else 0f
                while (x < w + step) {
                    val n = (row * 73 + col * 151 + row * col * 7) % 97
                    draw(x + (n % 13 - 6) * density * 2f, y + (n % 11 - 5) * density * 2f, n)
                    x += step
                    col++
                }
                y += step
                row++
            }
        }

        private fun shade(canvas: Canvas, w: Float, h: Float, top: String, bottom: String) {
            paint.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor(top), Color.parseColor(bottom), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
        }

        /** Snowflakes over a deep green that warms to red at the bottom. */
        private fun drawChristmas(canvas: Canvas, w: Float, h: Float) {
            if (night) shade(canvas, w, h, "#0D1A12", "#1F0F0E") else shade(canvas, w, h, "#F2FAF3", "#FCEFED")
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            scatter(w, h, 76f) { x, y, n ->
                val r = (5f + n % 5) * density
                paint.strokeWidth = 1.3f * density
                paint.color = if (night) Color.argb(30 + n % 22, 255, 255, 255)
                else if (n % 2 == 0) Color.argb(46, 179, 38, 30) else Color.argb(46, 46, 125, 50)
                canvas.save()
                canvas.translate(x, y)
                canvas.rotate((n * 11 % 60).toFloat())
                for (arm in 0 until 3) {
                    canvas.drawLine(-r, 0f, r, 0f, paint)
                    canvas.drawLine(r * 0.55f, 0f, r * 0.8f, r * 0.25f, paint)
                    canvas.drawLine(r * 0.55f, 0f, r * 0.8f, -r * 0.25f, paint)
                    canvas.drawLine(-r * 0.55f, 0f, -r * 0.8f, r * 0.25f, paint)
                    canvas.drawLine(-r * 0.55f, 0f, -r * 0.8f, -r * 0.25f, paint)
                    canvas.rotate(60f)
                }
                canvas.restore()
            }
            paint.style = Paint.Style.FILL
        }

        /** Gold sparks and confetti on a midnight sky. */
        private fun drawNewYear(canvas: Canvas, w: Float, h: Float) {
            if (night) shade(canvas, w, h, "#0B0D1C", "#1A1326") else shade(canvas, w, h, "#F7F6FF", "#FFF5DC")
            paint.style = Paint.Style.FILL
            scatter(w, h, 58f) { x, y, n ->
                val gold = n % 3 != 0
                paint.color = if (night) {
                    if (gold) Color.argb(60 + n % 40, 255, 212, 94) else Color.argb(40 + n % 30, 255, 255, 255)
                } else {
                    if (gold) Color.argb(70 + n % 30, 196, 140, 0) else Color.argb(50, 109, 63, 192)
                }
                if (n % 4 == 0) {
                    // a four-point spark
                    val r = (4f + n % 4) * density
                    path.reset()
                    path.moveTo(x, y - r)
                    path.quadTo(x, y, x + r, y)
                    path.quadTo(x, y, x, y + r)
                    path.quadTo(x, y, x - r, y)
                    path.quadTo(x, y, x, y - r)
                    path.close()
                    canvas.drawPath(path, paint)
                } else if (n % 4 == 1) {
                    // a strip of confetti
                    canvas.save()
                    canvas.rotate((n * 17 % 180).toFloat(), x, y)
                    canvas.drawRect(x - 3f * density, y - 1.2f * density, x + 3f * density, y + 1.2f * density, paint)
                    canvas.restore()
                } else {
                    canvas.drawCircle(x, y, (1f + n % 2) * density, paint)
                }
            }
        }

        /** A moon, bats and stars on a purple night. */
        private fun drawHalloween(canvas: Canvas, w: Float, h: Float) {
            if (night) shade(canvas, w, h, "#150E22", "#0E0A12") else shade(canvas, w, h, "#F6F0FC", "#FFF1E4")
            paint.style = Paint.Style.FILL
            // moon
            paint.color = if (night) Color.argb(46, 255, 190, 110) else Color.argb(60, 255, 150, 60)
            canvas.drawCircle(w * 0.8f, h * 0.16f, 46f * density, paint)
            scatter(w, h, 92f) { x, y, n ->
                if (n % 3 == 0) {
                    // a bat: two scalloped wings and a small body
                    val s = (0.8f + (n % 4) * 0.12f) * density
                    paint.color = if (night) Color.argb(34, 185, 162, 255) else Color.argb(40, 91, 45, 166)
                    path.reset()
                    path.moveTo(x, y - 2f * s)
                    path.lineTo(x + 2f * s, y - 5f * s)
                    path.lineTo(x + 3f * s, y - 2f * s)
                    path.quadTo(x + 9f * s, y - 7f * s, x + 16f * s, y - 1f * s)
                    path.quadTo(x + 12f * s, y - 1f * s, x + 11f * s, y + 3f * s)
                    path.quadTo(x + 8f * s, y, x + 6f * s, y + 4f * s)
                    path.quadTo(x + 3f * s, y + 1f * s, x, y + 6f * s)
                    path.quadTo(x - 3f * s, y + 1f * s, x - 6f * s, y + 4f * s)
                    path.quadTo(x - 8f * s, y, x - 11f * s, y + 3f * s)
                    path.quadTo(x - 12f * s, y - 1f * s, x - 16f * s, y - 1f * s)
                    path.quadTo(x - 9f * s, y - 7f * s, x - 3f * s, y - 2f * s)
                    path.lineTo(x - 2f * s, y - 5f * s)
                    path.close()
                    canvas.drawPath(path, paint)
                } else {
                    paint.color = if (night) Color.argb(40 + n % 30, 255, 138, 61) else Color.argb(60, 194, 65, 12)
                    canvas.drawCircle(x, y, (1f + n % 2) * density, paint)
                }
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }
}
