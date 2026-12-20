/*
 *  Ne ljuti se čovječe: the animated board.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.ludo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import cx.ring.R
import net.jami.games.ludo.LudoBoard
import net.jami.games.ludo.LudoGame
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws the cross-shaped board with every piece, slides pieces field by field when a move is
 * played (by this phone or when one arrives), bounces captured pieces back to their base and
 * pulses the pieces the player may move.
 */
class PugLudoBoardView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    /** Called when the player taps a piece they may move. */
    var onPieceTapped: ((Int) -> Unit)? = null

    /** A preview is a small board on the chat card that can't be touched. */
    var preview = false

    private var game: LudoGame? = null
    /** Colours shown before the game starts. */
    private var emptyColours: IntArray? = null
    /** Pieces of [mySeat] that may be tapped now, empty when it isn't my turn. */
    private var tappable: List<Int> = emptyList()
    private var mySeat = -1

    /** Where each piece is drawn: board coordinates in cells, animated. */
    private val drawX = HashMap<Pair<Int, Int>, Float>()
    private val drawY = HashMap<Pair<Int, Int>, Float>()
    private val lift = HashMap<Pair<Int, Int>, Float>()

    private val queue = ArrayDeque<() -> Unit>()
    private var animating = false
    private var pulse = 0f
    private val pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { pulse = it.animatedValue as Float; if (tappable.isNotEmpty()) invalidate() }
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val rect = RectF()

    private val colourIds = intArrayOf(R.color.ludo_amber, R.color.ludo_red, R.color.ludo_blue, R.color.ludo_green)
    fun colourInt(colour: Int) = context.getColor(colourIds[colour])

    private val boardColour get() = context.getColor(R.color.surface_container)
    private val fieldColour get() = context.getColor(R.color.surface_container_highest)
    private val lineColour get() = context.getColor(R.color.outline)
    private val night get() = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!preview) pulseAnimator.start()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        var side = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) w else min(w, h)
        if (preview) side = min(side, (200 * resources.displayMetrics.density).toInt())
        setMeasuredDimension(side, side)
    }

    /** Shows [game] at once, without animation. */
    fun show(game: LudoGame, mySeat: Int) {
        this.game = game
        emptyColours = null
        this.mySeat = mySeat
        queue.clear()
        drawX.clear(); drawY.clear(); lift.clear()
        for (p in 0 until game.players) for (i in 0 until LudoBoard.PIECES) place(game, p, i, game.positions[p][i])
        updateTappable()
        invalidate()
    }

    /** Shows an empty board for a game that hasn't started, with the colours that will play. */
    fun showEmpty(seats: Int) {
        game = null
        emptyColours = LudoBoard.coloursFor(seats.coerceIn(2, 4))
        drawX.clear(); drawY.clear(); lift.clear()
        tappable = emptyList()
        invalidate()
    }

    /** Slides the piece of one move (taken from the game's log) and knocks captured pieces home. */
    fun animateMove(game: LudoGame, step: LudoGame.Step.Moved, onDone: () -> Unit) {
        if (this.game == null || drawX.isEmpty()) { onDone(); return }
        this.game = game
        tappable = emptyList()
        queue.add { runMove(game, step) }
        queue.add { onDone(); next() }
        if (!animating) next()
    }

    private fun next() {
        val job = queue.removeFirstOrNull()
        animating = job != null
        job?.invoke()
    }

    private fun place(game: LudoGame, player: Int, piece: Int, rel: Int) {
        val c = LudoBoard.cellOf(game.colourOf(player), piece, rel)
        val key = player to piece
        drawX[key] = c.x + 0.5f
        drawY[key] = c.y + 0.5f
        lift[key] = 0f
    }

    private fun updateTappable() {
        val g = game
        tappable = if (g != null && !g.finished && g.turn == mySeat) g.legal else emptyList()
    }

    private fun runMove(game: LudoGame, step: LudoGame.Step.Moved) {
        val colour = game.colourOf(step.player)
        val cells = ArrayList<LudoBoard.Cell>()
        if (step.from == LudoBoard.BASE) cells.add(LudoBoard.cellOf(colour, step.piece, 0))
        else for (r in step.from + 1..step.to) cells.add(LudoBoard.cellOf(colour, step.piece, r))
        val key = step.player to step.piece
        val startX = drawX[key] ?: return next()
        val startY = drawY[key] ?: return next()
        val xs = floatArrayOf(startX) + cells.map { it.x + 0.5f }
        val ys = floatArrayOf(startY) + cells.map { it.y + 0.5f }
        val hops = cells.size
        ValueAnimator.ofFloat(0f, hops.toFloat()).apply {
            duration = (hops * 170L).coerceAtLeast(260L)
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                val i = t.toInt().coerceAtMost(hops - 1)
                val f = t - i
                val e = AccelerateDecelerateInterpolator().getInterpolation(f.coerceIn(0f, 1f))
                drawX[key] = xs[i] + (xs[i + 1] - xs[i]) * e
                drawY[key] = ys[i] + (ys[i + 1] - ys[i]) * e
                lift[key] = sin(f * Math.PI).toFloat() * 0.35f
                invalidate()
            }
            doOnEnd {
                lift[key] = 0f
                if (step.captured.isEmpty()) next() else knockHome(game, step.captured)
            }
            start()
        }
    }

    private fun knockHome(game: LudoGame, captured: List<Pair<Int, Int>>) {
        val from = captured.associateWith { (drawX[it] ?: 0f) to (drawY[it] ?: 0f) }
        val to = captured.associateWith {
            val c = LudoBoard.baseCell(game.colourOf(it.first), it.second); (c.x + 0.5f) to (c.y + 0.5f)
        }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                for (k in captured) {
                    val a = from[k]!!; val b = to[k]!!
                    drawX[k] = a.first + (b.first - a.first) * t
                    drawY[k] = a.second + (b.second - a.second) * t
                    lift[k] = sin(t * Math.PI).toFloat() * 1.2f
                }
                invalidate()
            }
            doOnEnd { captured.forEach { lift[it] = 0f }; next() }
            start()
        }
    }

    private inline fun ValueAnimator.doOnEnd(crossinline action: () -> Unit) {
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = action()
        })
    }

    override fun onDraw(canvas: Canvas) {
        val g = game
        val s = width / LudoBoard.GRID.toFloat()
        // Board
        fill.color = boardColour
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, s * 0.6f, s * 0.6f, fill)
        val colours = g?.colours ?: emptyColours ?: intArrayOf(0, 1, 2, 3)
        // Corner yards behind each base
        for (colour in 0 until LudoBoard.COLOURS) {
            val c = LudoBoard.baseCell(colour, 0)
            fill.color = ColorUtils.setAlphaComponent(colourInt(colour), if (colour in colours) 60 else 22)
            rect.set(c.x * s + s * 0.08f, c.y * s + s * 0.08f, (c.x + 2) * s - s * 0.08f, (c.y + 2) * s - s * 0.08f)
            canvas.drawRoundRect(rect, s * 0.5f, s * 0.5f, fill)
        }
        // Path between fields
        stroke.color = lineColour
        stroke.strokeWidth = s * 0.07f
        path.reset()
        LudoBoard.loop.forEachIndexed { i, c ->
            if (i == 0) path.moveTo((c.x + 0.5f) * s, (c.y + 0.5f) * s) else path.lineTo((c.x + 0.5f) * s, (c.y + 0.5f) * s)
        }
        path.close()
        canvas.drawPath(path, stroke)
        // Loop fields; start fields wear their colour
        for ((i, c) in LudoBoard.loop.withIndex()) {
            val startOf = if (i % 10 == 0) i / 10 else -1
            drawField(canvas, c, s, if (startOf >= 0) colourInt(startOf) else fieldColour, startOf >= 0)
        }
        for (colour in 0 until LudoBoard.COLOURS) {
            val col = colourInt(colour)
            for (k in 0 until LudoBoard.PIECES) {
                drawField(canvas, LudoBoard.finishCell(colour, k), s, ColorUtils.setAlphaComponent(col, 150 + k * 25), false)
                drawField(canvas, LudoBoard.baseCell(colour, k), s, ColorUtils.blendARGB(fieldColour, col, 0.25f), false)
            }
        }
        drawCentre(canvas, s)
        if (g == null) {
            // Before the game starts, every playing colour waits in its base.
            for (colour in colours) for (i in 0 until LudoBoard.PIECES) {
                val c = LudoBoard.baseCell(colour, i)
                drawPawn(canvas, (c.x + 0.5f) * s, (c.y + 0.5f) * s, s, colourInt(colour), 0f, 0f)
            }
            return
        }
        // Pieces: lower rows first, lifted pieces on top.
        val keys = drawX.keys.filter { !g.resigned[it.first] }.sortedWith(compareBy({ lift[it] ?: 0f }, { drawY[it] ?: 0f }))
        for (key in keys) {
            val (player, piece) = key
            val x = drawX[key]!! * s
            val y = drawY[key]!! * s
            val l = lift[key] ?: 0f
            var glow = 0f
            if (player == mySeat && piece in tappable && !animating) glow = 0.5f + 0.5f * sin(pulse * 2 * Math.PI).toFloat()
            drawPawn(canvas, x, y - l * s, s, colourInt(g.colourOf(player)), l, glow)
        }
        // Where a tappable piece would land
        if (!animating) for (piece in tappable) {
            val to = g.target(piece) ?: continue
            val c = LudoBoard.cellOf(g.colourOf(mySeat), piece, to)
            stroke.color = colourInt(g.colourOf(mySeat))
            stroke.strokeWidth = s * 0.06f
            stroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(s * 0.12f, s * 0.08f), pulse * s * 0.4f)
            canvas.drawCircle((c.x + 0.5f) * s, (c.y + 0.5f) * s, s * 0.36f, stroke)
            stroke.pathEffect = null
        }
    }

    private fun drawField(canvas: Canvas, c: LudoBoard.Cell, s: Float, colour: Int, ring: Boolean) {
        val cx = (c.x + 0.5f) * s
        val cy = (c.y + 0.5f) * s
        fill.color = colour
        canvas.drawCircle(cx, cy, s * 0.40f, fill)
        stroke.color = ColorUtils.setAlphaComponent(lineColour, 160)
        stroke.strokeWidth = s * 0.035f
        canvas.drawCircle(cx, cy, s * 0.40f, stroke)
        if (ring) {
            stroke.color = if (night) Color.argb(110, 0, 0, 0) else Color.argb(150, 255, 255, 255)
            stroke.strokeWidth = s * 0.05f
            canvas.drawCircle(cx, cy, s * 0.24f, stroke)
        }
    }

    /** A paw print in the middle of the board. */
    private fun drawCentre(canvas: Canvas, s: Float) {
        val cx = 5.5f * s
        val cy = 5.5f * s
        fill.color = context.getColor(R.color.accent)
        canvas.drawOval(cx - s * 0.2f, cy - s * 0.02f, cx + s * 0.2f, cy + s * 0.3f, fill)
        for ((dx, dy) in listOf(-0.27f to -0.08f, -0.1f to -0.26f, 0.1f to -0.26f, 0.27f to -0.08f)) {
            canvas.drawOval(cx + (dx - 0.08f) * s, cy + (dy - 0.1f) * s, cx + (dx + 0.08f) * s, cy + (dy + 0.1f) * s, fill)
        }
    }

    /** A rounded pawn with a soft shine, its shadow shrinking as it lifts. */
    private fun drawPawn(canvas: Canvas, x: Float, y: Float, s: Float, colour: Int, lift: Float, glow: Float) {
        val baseY = y + lift * s
        fill.shader = null
        fill.color = Color.argb((70 * (1f - lift.coerceAtMost(1f) * 0.6f)).toInt(), 0, 0, 0)
        val sw = s * 0.30f * (1f - lift.coerceAtMost(1f) * 0.3f)
        canvas.drawOval(x - sw, baseY + s * 0.14f, x + sw, baseY + s * 0.30f, fill)
        if (glow > 0f) {
            fill.color = ColorUtils.setAlphaComponent(colour, (90 * glow).toInt())
            canvas.drawCircle(x, y, s * (0.44f + 0.06f * glow), fill)
        }
        val dark = ColorUtils.blendARGB(colour, Color.BLACK, 0.35f)
        val light = ColorUtils.blendARGB(colour, Color.WHITE, 0.45f)
        // Body. The paint must be opaque again: its alpha also fades a shader.
        fill.color = Color.BLACK
        path.reset()
        path.moveTo(x - s * 0.27f, y + s * 0.24f)
        path.quadTo(x - s * 0.24f, y - s * 0.02f, x - s * 0.09f, y - s * 0.08f)
        path.lineTo(x + s * 0.09f, y - s * 0.08f)
        path.quadTo(x + s * 0.24f, y - s * 0.02f, x + s * 0.27f, y + s * 0.24f)
        path.close()
        fill.shader = RadialGradient(x - s * 0.1f, y, s * 0.4f, light, dark, Shader.TileMode.CLAMP)
        canvas.drawPath(path, fill)
        rect.set(x - s * 0.29f, y + s * 0.16f, x + s * 0.29f, y + s * 0.30f)
        canvas.drawOval(rect, fill)
        // Head
        fill.shader = RadialGradient(x - s * 0.06f, y - s * 0.24f, s * 0.2f, light, colour, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y - s * 0.16f, s * 0.15f, fill)
        fill.shader = null
        stroke.color = ColorUtils.setAlphaComponent(dark, 200)
        stroke.strokeWidth = s * 0.025f
        canvas.drawCircle(x, y - s * 0.16f, s * 0.15f, stroke)
        canvas.drawPath(path, stroke)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val g = game ?: return false
        if (preview || tappable.isEmpty() || animating) return false
        if (event.action == MotionEvent.ACTION_DOWN) return true
        if (event.action != MotionEvent.ACTION_UP) return true
        val s = width / LudoBoard.GRID.toFloat()
        val bx = event.x / s
        val by = event.y / s
        var best = -1
        var bestDist = 0.75f
        for (piece in tappable) {
            val key = mySeat to piece
            val d = hypot((drawX[key] ?: continue) - bx, (drawY[key] ?: continue) - (by + 0.1f))
            if (d < bestDist) { best = piece; bestDist = d }
            // Tapping the landing field works too.
            val to = g.target(piece) ?: continue
            val c = LudoBoard.cellOf(g.colourOf(mySeat), piece, to)
            if (abs(c.x + 0.5f - bx) < 0.5f && abs(c.y + 0.5f - by) < 0.5f && bestDist > 0.3f) { best = piece; bestDist = 0.3f }
        }
        if (best >= 0) {
            tappable = emptyList()
            performClick()
            onPieceTapped?.invoke(best)
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
