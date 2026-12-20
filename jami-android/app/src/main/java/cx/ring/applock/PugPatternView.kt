/*
 *  Pug app lock: 3 x 3 pattern input.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.applock

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.google.android.material.color.MaterialColors
import kotlin.math.hypot
import kotlin.math.min

/** Draw a path through the dots of a 3 x 3 grid. Reports the dots as "0-4-8". */
class PugPatternView(context: Context) : View(context) {
    var onPattern: ((String) -> Unit)? = null

    private val selected = mutableListOf<Int>()
    private var touchX = -1f
    private var touchY = -1f
    private var error = false

    private val accent = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private val muted = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutline)
    private val errorColor = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 8f * resources.displayMetrics.density
    }

    private fun cell() = min(width, height) / 3f
    private fun left() = (width - cell() * 3) / 2
    private fun top() = (height - cell() * 3) / 2
    private fun cx(i: Int) = left() + cell() * (i % 3 + 0.5f)
    private fun cy(i: Int) = top() + cell() * (i / 3 + 0.5f)

    fun showError() {
        error = true
        invalidate()
        postDelayed({ clear() }, 700)
    }

    fun clear() {
        selected.clear()
        error = false
        touchX = -1f
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val size = min(w, (300 * resources.displayMetrics.density).toInt())
        setMeasuredDimension(w, size)
    }

    override fun onDraw(canvas: Canvas) {
        val color = if (error) errorColor else accent
        line.color = color
        line.alpha = 170
        for (k in 1 until selected.size)
            canvas.drawLine(cx(selected[k - 1]), cy(selected[k - 1]), cx(selected[k]), cy(selected[k]), line)
        if (selected.isNotEmpty() && touchX >= 0)
            canvas.drawLine(cx(selected.last()), cy(selected.last()), touchX, touchY, line)
        val r = 9f * resources.displayMetrics.density
        for (i in 0 until 9) {
            val on = i in selected
            dot.color = if (on) color else muted
            canvas.drawCircle(cx(i), cy(i), if (on) r * 1.4f else r, dot)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                clear()
                parent?.requestDisallowInterceptTouchEvent(true)
                hit(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> hit(event.x, event.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchX = -1f
                invalidate()
                if (selected.isNotEmpty()) onPattern?.invoke(selected.joinToString("-"))
                return true
            }
        }
        touchX = event.x
        touchY = event.y
        invalidate()
        return true
    }

    private fun hit(x: Float, y: Float) {
        for (i in 0 until 9) {
            if (i !in selected && hypot(x - cx(i), y - cy(i)) < cell() * 0.3f) {
                selected.add(i)
                performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            }
        }
    }
}
