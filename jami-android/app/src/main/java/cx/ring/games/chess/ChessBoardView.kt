/*
 *  Pug chess: the board.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.chess

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import cx.ring.R
import cx.ring.utils.PugAccent
import net.jami.games.Chess
import kotlin.math.min

/**
 * A chess board in Pug's colours: the squares are tinted with the chosen accent and follow
 * dark and light mode. Pieces slide into place, captured pieces fade out, legal moves show as
 * dots, and a king in check glows. Moves are made by tapping or by dragging a piece.
 */
class ChessBoardView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    interface Listener {
        /** The user made a legal move. Promotions arrive with no piece; the screen asks which one. */
        fun onMove(move: Chess.Move)
    }

    var listener: Listener? = null
    /** A preview is a small board with no labels that can't be touched. */
    var preview = false
        set(v) { field = v; invalidate() }
    /** True while the user may move. */
    var interactive = false
        set(v) { field = v; if (!v) { selected = -1; dragFrom = -1 }; invalidate() }
    /** Shows black at the bottom. */
    var flipped = false
        set(v) { field = v; invalidate() }

    private var position: Chess.Position = Chess.Position.start()
    private var lastMove: Chess.Move? = null
    private var selected = -1
    private var targets: List<Chess.Move> = emptyList()

    private var dragFrom = -1
    private var dragX = 0f
    private var dragY = 0f
    private var downSquare = -1
    private var moved = false
    /** The square a dragged piece was dropped on; that move needs no slide. */
    private var droppedOn = -1

    private class Slide(val piece: Char, val from: Int, val to: Int)
    private var slides: List<Slide> = emptyList()
    private var fading: Pair<Char, Int>? = null
    private var progress = 1f
    private var animator: ValueAnimator? = null
    private var checkPulse = 0f
    private var pulseAnimator: ValueAnimator? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val rect = RectF()
    private val pieces = HashMap<Char, Drawable>()
    private val shadows = HashMap<Char, Drawable>()

    private var lightColor = 0
    private var darkColor = 0
    private var accent = 0

    init {
        loadColors()
        // Rounded corners, and a soft shadow under the board when it has elevation.
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, view.width * if (preview) 0.035f else 0.045f)
            }
        }
        clipToOutline = true
    }

    private fun loadColors() {
        accent = PugAccent.color(context, R.attr.pugAccent)
        // Night: dark walnut squares with a faint touch of the chosen accent.
        lightColor = ColorUtils.blendARGB(0xFF6B5A48.toInt(), accent, 0.06f)
        darkColor = ColorUtils.blendARGB(0xFF43382D.toInt(), accent, 0.04f)
    }

    private fun drawableFor(p: Char): Drawable? {
        if (p == Chess.EMPTY) return null
        return pieces.getOrPut(p) { ContextCompat.getDrawable(context, ChessPieces.drawable(p))!!.mutate() }
    }

    /** The same piece as a soft dark shape, drawn a little lower as its shadow. */
    private fun shadowFor(p: Char): Drawable? {
        if (p == Chess.EMPTY) return null
        return shadows.getOrPut(p) {
            ContextCompat.getDrawable(context, ChessPieces.drawable(p))!!.constantState!!.newDrawable().mutate().apply {
                colorFilter = android.graphics.PorterDuffColorFilter(Color.BLACK, android.graphics.PorterDuff.Mode.SRC_IN)
            }
        }
    }

    /**
     * Shows a position. When [animateFrom] is the position before [move], the move slides in.
     */
    fun setPosition(pos: Chess.Position, move: Chess.Move?, animateFrom: Chess.Position? = null) {
        val before = animateFrom
        position = pos
        lastMove = move
        selected = -1
        targets = emptyList()
        animator?.cancel()
        val dropped = droppedOn
        droppedOn = -1
        if (before != null && move != null && !preview && move.to != dropped) {
            val piece = before[move.from]
            val list = arrayListOf(Slide(pos[move.to], move.from, move.to))
            if (before.isCastle(move)) {
                val rookFrom = if (move.to > move.from) move.from + 3 else move.from - 4
                val rookTo = if (move.to > move.from) move.from + 1 else move.from - 1
                list.add(Slide(before[rookFrom], rookFrom, rookTo))
            }
            fading = when {
                before.isEnPassant(move) -> before[move.to + if (Chess.isWhite(piece)) -8 else 8] to
                    (move.to + if (Chess.isWhite(piece)) -8 else 8)
                before[move.to] != Chess.EMPTY -> before[move.to] to move.to
                else -> null
            }
            slides = list
            progress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 260
                interpolator = DecelerateInterpolator(1.6f)
                addUpdateListener { progress = it.animatedValue as Float; invalidate() }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        slides = emptyList(); fading = null; progress = 1f; invalidate()
                        if (position.inCheck()) pulseCheck()
                    }
                })
                start()
            }
        } else {
            slides = emptyList()
            fading = null
            progress = 1f
            if (pos.inCheck() && !preview) pulseCheck()
        }
        invalidate()
    }

    private fun pulseCheck() {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f, 0f, 1f, 0.6f).apply {
            duration = 900
            addUpdateListener { checkPulse = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animator?.cancel()
        pulseAnimator?.cancel()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val size = when {
            MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED -> w
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED -> h
            else -> min(w, h)
        }
        setMeasuredDimension(size, size)
    }

    private val inset: Float get() = 0f
    private val cell: Float get() = (width - 2 * inset) / 8f

    private fun col(sq: Int) = if (flipped) 7 - Chess.file(sq) else Chess.file(sq)
    private fun row(sq: Int) = if (flipped) Chess.rank(sq) else 7 - Chess.rank(sq)
    private fun left(sq: Int) = inset + col(sq) * cell
    private fun top(sq: Int) = inset + row(sq) * cell

    private fun squareAt(x: Float, y: Float): Int {
        val c = ((x - inset) / cell).toInt()
        val r = ((y - inset) / cell).toInt()
        if (x < inset || y < inset || c !in 0..7 || r !in 0..7) return -1
        val f = if (flipped) 7 - c else c
        val rk = if (flipped) r else 7 - r
        return rk * 8 + f
    }

    override fun onDraw(canvas: Canvas) {
        val c = cell
        paint.style = Paint.Style.FILL

        val movingTo = slides.map { it.to }.toSet()
        for (sq in 0 until 64) {
            val l = left(sq); val t = top(sq)
            val light = (Chess.file(sq) + Chess.rank(sq)) % 2 == 1
            paint.color = if (light) lightColor else darkColor
            canvas.drawRect(l, t, l + c, t + c, paint)
            val lm = lastMove
            if (lm != null && (sq == lm.from || sq == lm.to)) {
                paint.color = ColorUtils.setAlphaComponent(accent, 110)
                canvas.drawRect(l, t, l + c, t + c, paint)
            }
            if (sq == selected || sq == dragFrom) {
                paint.color = ColorUtils.setAlphaComponent(accent, 170)
                canvas.drawRect(l, t, l + c, t + c, paint)
            }
        }

        // Check glow under the king.
        if (position.inCheck() && progress >= 1f) {
            val k = position.kingSquare(position.whiteToMove)
            if (k >= 0) {
                val cx = left(k) + c / 2; val cy = top(k) + c / 2
                val strength = if (preview) 0.8f else 0.55f + 0.45f * checkPulse
                paint.shader = RadialGradient(cx, cy, c * 0.72f,
                    intArrayOf(Color.argb((230 * strength).toInt(), 230, 40, 30), Color.argb((120 * strength).toInt(), 230, 60, 30), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                canvas.drawRect(left(k), top(k), left(k) + c, top(k) + c, paint)
                paint.shader = null
            }
        }

        if (!preview) drawLabels(canvas)

        // Pieces at rest.
        for (sq in 0 until 64) {
            val p = position[sq]
            if (p == Chess.EMPTY || sq in movingTo || sq == dragFrom) continue
            drawPiece(canvas, p, left(sq), top(sq), c, 255)
        }
        // A captured piece fades and shrinks while the capturer arrives.
        fading?.let { (p, sq) ->
            val shrink = c * 0.25f * progress
            drawPiece(canvas, p, left(sq) + shrink / 2, top(sq) + shrink / 2, c - shrink, (255 * (1 - progress)).toInt())
        }

        // Legal move dots and capture rings.
        val from = if (dragFrom >= 0) dragFrom else selected
        if (from >= 0) {
            for (m in targets.distinctBy { it.to }) {
                val cx = left(m.to) + c / 2; val cy = top(m.to) + c / 2
                paint.color = ColorUtils.setAlphaComponent(0xFFF5E9D8.toInt(), 95)
                if (position.isCapture(m)) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = c * 0.09f
                    canvas.drawCircle(cx, cy, c * 0.43f, paint)
                    paint.style = Paint.Style.FILL
                } else {
                    canvas.drawCircle(cx, cy, c * 0.16f, paint)
                }
            }
        }

        // Sliding pieces.
        for (s in slides) {
            val x = left(s.from) + (left(s.to) - left(s.from)) * progress
            val y = top(s.from) + (top(s.to) - top(s.from)) * progress
            drawPiece(canvas, s.piece, x, y, c, 255)
        }

        // The piece under the finger, a little larger.
        if (dragFrom >= 0 && moved) {
            val p = position[dragFrom]
            val size = c * 1.35f
            drawPiece(canvas, p, dragX - size / 2, dragY - size * 0.75f, size, 255)
        } else if (dragFrom >= 0) {
            drawPiece(canvas, position[dragFrom], left(dragFrom), top(dragFrom), c, 255)
        }
    }

    private fun drawLabels(canvas: Canvas) {
        val c = cell
        labelPaint.textSize = c * 0.2f
        for (i in 0..7) {
            // Files along the bottom row.
            val f = if (flipped) 7 - i else i
            val bottom = (if (flipped) 7 else 0) * 8 + f
            labelPaint.color = LABEL_COLOR
            canvas.drawText(('a' + f).toString(), left(bottom) + c * 0.80f, top(bottom) + c * 0.93f, labelPaint)
            // Ranks along the left column.
            val rk = if (flipped) i else 7 - i
            val side = rk * 8 + (if (flipped) 7 else 0)
            labelPaint.color = LABEL_COLOR
            canvas.drawText(('1' + rk).toString(), left(side) + c * 0.06f, top(side) + c * 0.22f, labelPaint)
        }
    }

    private fun drawPiece(canvas: Canvas, p: Char, x: Float, y: Float, size: Float, alpha: Int) {
        val d = drawableFor(p) ?: return
        val pad = size * 0.05f
        if (!preview) shadowFor(p)?.let { sh ->
            val dy = size * 0.035f
            sh.setBounds((x + pad).toInt(), (y + pad + dy).toInt(), (x + size - pad).toInt(), (y + size - pad + dy).toInt())
            sh.alpha = (alpha * 0.22f).toInt().coerceIn(0, 255)
            sh.draw(canvas)
        }
        d.setBounds((x + pad).toInt(), (y + pad).toInt(), (x + size - pad).toInt(), (y + size - pad).toInt())
        d.alpha = alpha.coerceIn(0, 255)
        d.draw(canvas)
    }

    private fun ownPiece(sq: Int): Boolean {
        val p = position[sq]
        return p != Chess.EMPTY && Chess.isWhite(p) == position.whiteToMove
    }

    private fun select(sq: Int) {
        selected = sq
        targets = if (sq >= 0) position.legalMovesFrom(sq) else emptyList()
        invalidate()
    }

    private fun tryMove(to: Int): Boolean {
        val from = if (dragFrom >= 0) dragFrom else selected
        val candidates = targets.filter { it.from == from && it.to == to }
        if (candidates.isEmpty()) return false
        val move = if (candidates.size > 1) Chess.Move(from, to, null) else candidates[0]
        selected = -1
        targets = emptyList()
        droppedOn = if (moved) to else -1
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        listener?.onMove(move)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (preview || !interactive || progress < 1f) return preview.not() && super.onTouchEvent(event)
        val sq = squareAt(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downSquare = sq
                moved = false
                if (sq >= 0 && ownPiece(sq)) {
                    if (selected != sq) select(sq)
                    dragFrom = sq
                    dragX = event.x; dragY = event.y
                } else if (selected >= 0 && sq >= 0) {
                    if (!tryMove(sq)) select(-1)
                } else select(-1)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (dragFrom >= 0) {
                if (!moved && (sq != downSquare)) moved = true
                dragX = event.x; dragY = event.y
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                if (dragFrom >= 0) {
                    val from = dragFrom
                    if (moved && sq >= 0 && sq != from) {
                        if (!tryMove(sq)) { dragFrom = -1; select(from) }
                    }
                    dragFrom = -1
                }
                moved = false
                invalidate()
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> { dragFrom = -1; moved = false; invalidate() }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private companion object {
        /** Soft cream, readable on both walnut squares. */
        const val LABEL_COLOR = 0x8CF5E9D8.toInt()
    }
}
