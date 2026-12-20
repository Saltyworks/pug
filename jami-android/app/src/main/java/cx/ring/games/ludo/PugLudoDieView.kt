/*
 *  Ne ljuti se čovječe: the animated die.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.ludo

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** A die that tumbles and lands on a face. Face 0 shows a blank die with a question mark. */
class PugLudoDieView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var face = 0
        private set
    var tint: Int = Color.WHITE
        set(value) { field = value; invalidate() }
    val rolling get() = animator?.isRunning == true

    private var angle = 0f
    private var hop = 0f
    private var squash = 1f
    private var animator: ValueAnimator? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun setFace(value: Int) {
        animator?.cancel()
        face = value
        angle = 0f; hop = 0f; squash = 1f
        invalidate()
    }

    /** Tumbles for a moment and lands on [value], then calls [onLanded]. */
    fun roll(value: Int, onLanded: () -> Unit) {
        animator?.cancel()
        val spins = 2 + Random.nextInt(2)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 820
            interpolator = DecelerateInterpolator(1.6f)
            var lastFlip = -1
            addUpdateListener {
                val t = it.animatedValue as Float
                angle = t * 360f * spins
                // Two hops, the second one smaller.
                hop = abs(sin(t * Math.PI * 2)).toFloat() * (1f - t) * 0.35f
                squash = 1f - 0.12f * abs(sin(t * Math.PI * 4)).toFloat() * (1f - t)
                val flip = (t * 10).toInt()
                if (t < 0.85f && flip != lastFlip) {
                    lastFlip = flip
                    var f: Int
                    do { f = 1 + Random.nextInt(6) } while (f == face)
                    face = f
                } else if (t >= 0.85f) face = value
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    face = value; angle = 0f; hop = 0f; squash = 1f
                    invalidate()
                    if (!cancelled) onLanded()
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width, height) * 0.72f
        val cx = width / 2f
        val cy = height / 2f + size * 0.08f
        // Shadow stays on the ground.
        fill.shader = null
        fill.color = Color.argb((60 * (1f - hop)).toInt(), 0, 0, 0)
        canvas.drawOval(cx - size * 0.45f, cy + size * 0.42f, cx + size * 0.45f, cy + size * 0.56f, fill)
        canvas.save()
        canvas.translate(cx, cy - hop * size)
        canvas.rotate(angle)
        canvas.scale(1f, squash)
        val h = size / 2f
        rect.set(-h, -h, h, h)
        val top = ColorUtils.blendARGB(tint, Color.WHITE, 0.55f)
        val bottom = ColorUtils.blendARGB(tint, Color.WHITE, 0.15f)
        // Opaque again after the shadow: the paint's alpha also fades a shader.
        fill.color = Color.BLACK
        fill.shader = LinearGradient(0f, -h, 0f, h, top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, size * 0.2f, size * 0.2f, fill)
        fill.shader = null
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = size * 0.03f
        fill.color = ColorUtils.blendARGB(tint, Color.BLACK, 0.35f)
        canvas.drawRoundRect(rect, size * 0.2f, size * 0.2f, fill)
        fill.style = Paint.Style.FILL
        fill.color = Color.rgb(0x26, 0x1C, 0x14)
        val r = size * 0.085f
        val o = size * 0.26f
        fun pip(x: Float, y: Float) = canvas.drawCircle(x * o, y * o, r, fill)
        when (face) {
            1 -> pip(0f, 0f)
            2 -> { pip(-1f, -1f); pip(1f, 1f) }
            3 -> { pip(-1f, -1f); pip(0f, 0f); pip(1f, 1f) }
            4 -> { pip(-1f, -1f); pip(1f, -1f); pip(-1f, 1f); pip(1f, 1f) }
            5 -> { pip(-1f, -1f); pip(1f, -1f); pip(0f, 0f); pip(-1f, 1f); pip(1f, 1f) }
            6 -> { pip(-1f, -1f); pip(1f, -1f); pip(-1f, 0f); pip(1f, 0f); pip(-1f, 1f); pip(1f, 1f) }
            else -> {
                fill.textAlign = Paint.Align.CENTER
                fill.textSize = size * 0.55f
                fill.isFakeBoldText = true
                canvas.drawText("?", 0f, size * 0.19f, fill)
            }
        }
        canvas.restore()
    }
}
