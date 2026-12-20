/*
 *  Pug stories: an avatar inside a story ring.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.content.ContextCompat
import cx.ring.R
import kotlin.math.min

/**
 * Draws [avatar] in a ring cut into one arc per story: amber for stories
 * not seen yet, grey for the rest. With [showAdd], a small + badge sits
 * at the bottom right, for your own story.
 */
class StoryRingView(context: Context) : View(context) {
    var avatar: Drawable? = null
        set(value) { field = value; invalidate() }
    var segments = 0
        set(value) { field = value; invalidate() }
    var unseen = 0
        set(value) { field = value; invalidate() }
    var showAdd = false
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private val ringWidth = 2.6f * density
    private val gap = 3f * density
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ringWidth
        strokeCap = Paint.Cap.ROUND
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.accent) }
    private val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.background) }
    private val plusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.on_accent)
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val seenColor = ContextCompat.getColor(context, R.color.outline)
    private val amberStart = 0xFFF7B458.toInt()
    private val amberEnd = 0xFFE07B1F.toInt()
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val ringRadius = size / 2f - ringWidth / 2f
        val inner = (ringRadius - ringWidth / 2f - gap).toInt()
        avatar?.let {
            it.setBounds((cx - inner).toInt(), (cy - inner).toInt(), (cx + inner).toInt(), (cy + inner).toInt())
            it.draw(canvas)
        }
        if (segments > 0) {
            rect.set(cx - ringRadius, cy - ringRadius, cx + ringRadius, cy + ringRadius)
            val amber = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), amberStart, amberEnd, Shader.TileMode.CLAMP)
            val count = segments.coerceAtMost(24)
            val spacing = if (count > 1) 360f / count * 0.12f + 4f else 0f
            val sweep = 360f / count - spacing
            val seen = count - unseen.coerceIn(0, count)
            for (i in 0 until count) {
                if (i < seen) {
                    ringPaint.shader = null
                    ringPaint.color = seenColor
                } else {
                    ringPaint.shader = amber
                }
                canvas.drawArc(rect, -90f + i * (sweep + spacing) + spacing / 2f, if (count == 1) 360f else sweep, false, ringPaint)
            }
        }
        if (showAdd) {
            val r = size * 0.15f
            val bx = cx + size / 2f * 0.68f
            val by = cy + size / 2f * 0.68f
            canvas.drawCircle(bx, by, r + 2f * density, badgeBorder)
            canvas.drawCircle(bx, by, r, badgePaint)
            val arm = r * 0.5f
            canvas.drawLine(bx - arm, by, bx + arm, by, plusPaint)
            canvas.drawLine(bx, by - arm, bx, by + arm, plusPaint)
        }
    }
}
