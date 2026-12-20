/*
 *  Pug Words: the board and the player's rack, drawn in one view.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.words

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.res.ResourcesCompat
import cx.ring.R
import net.jami.games.words.Bonus
import net.jami.games.words.Placement
import net.jami.games.words.Tile
import net.jami.games.words.WordBoard
import net.jami.games.words.WordGame
import kotlin.math.max
import kotlin.math.min

/**
 * Shows the board with the rack under it. The player drags tiles from the rack to the board,
 * taps a placed tile to take it back, and drags rack tiles to reorder them. Tiles glide to
 * where they land, and the other player's last word pops in tile by tile.
 */
class PugWordsTableView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    /** A tile of this player's rack. [id] stays the same while the tile moves around. */
    private class Piece(val id: Int, val tile: Tile) {
        var cell = -1          // board cell while placed this turn, else -1
        var blankLetter = -1   // letter chosen for a blank
        // Animation: drawn position glides from (fromX, fromY) to the target.
        var fromX = Float.NaN
        var fromY = Float.NaN
        var animStart = 0L
        var drawX = 0f
        var drawY = 0f
    }

    var game: WordGame? = null
        private set
    private var mySeat = 0
    private var canPlay = false
    private val pieces = ArrayList<Piece>()       // all rack tiles, in rack order
    private var dragging: Piece? = null
    private var dragX = 0f
    private var dragY = 0f
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private val highlight = HashMap<Int, Long>()  // cell -> time its pop-in starts

    /** Called whenever the tiles on the board change, so the screen can update the Play button. */
    var onPlacementsChanged: (() -> Unit)? = null
    /** Called when a blank is dropped and needs a letter. Call the callback with a letter index, or -1 to cancel. */
    var onPickBlankLetter: ((done: (Int) -> Unit) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val font: Typeface = ResourcesCompat.getFont(context, R.font.pug_sans) ?: Typeface.DEFAULT
    private val fontBold: Typeface = Typeface.create(font, Typeface.BOLD)

    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = fontBold }
    private val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tileEdge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = fontBold }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT; typeface = fontBold }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()

    private val colEmpty = context.getColor(R.color.surface_container_high)
    private val colBoard = context.getColor(R.color.surface_container)
    private val colRackShelf = context.getColor(R.color.surface_container_highest)
    private val colAccent = context.getColor(R.color.accent)

    // Pug's own square colours: warm for word bonuses, sage for letter bonuses.
    private val colTW = Color.parseColor("#C8501A")
    private val colDW = Color.parseColor("#E9A23B")
    private val colTL = Color.parseColor("#4F7A62")
    private val colDL = Color.parseColor("#8DAE98")
    private val colTile = Color.parseColor("#F4E6C8")
    private val colTileEdge = Color.parseColor("#C9AE7E")
    private val colTileText = Color.parseColor("#2A1C0D")
    private val colTilePending = Color.parseColor("#FFD9A0")

    private var boardLeft = 0f
    private var boardTop = 0f
    private var cell = 0f
    private var rackTop = 0f
    private var rackCell = 0f
    private var rackLeft = 0f

    fun bind(game: WordGame, seat: Int, myTurn: Boolean, popLastMove: Boolean) {
        this.game = game
        mySeat = seat
        canPlay = myTurn && !game.finished
        pieces.clear()
        game.racks[seat].forEachIndexed { i, t -> pieces.add(Piece(i, t)) }
        highlight.clear()
        if (popLastMove) {
            val last = game.history.lastOrNull { it.seat != seat && it.kind == 'w' }
            val now = SystemClock.uptimeMillis() + 250
            last?.placements?.forEachIndexed { i, p -> highlight[p.row * WordBoard.SIZE + p.col] = now + i * 110L }
        }
        // New rack tiles slide up from below.
        val now = SystemClock.uptimeMillis()
        pieces.forEachIndexed { i, p -> p.fromX = Float.NaN; p.animStart = now + i * 40L }
        startTicker()
        onPlacementsChanged?.invoke()
        invalidate()
    }

    /** Shows only the board, small and not touchable, for the game's card in the chat. */
    var preview = false
        set(value) { field = value; requestLayout() }

    /** Points the view at a rebuilt copy of the same game, keeping the tiles being arranged. */
    fun rebind(game: WordGame) {
        this.game = game
        invalidate()
    }

    /** Shows a game on a preview board. */
    fun showPreview(game: WordGame?) {
        this.game = game
        pieces.clear()
        invalidate()
    }

    fun placements(): List<Placement> = pieces.filter { it.cell >= 0 }.map {
        Placement(it.cell / WordBoard.SIZE, it.cell % WordBoard.SIZE, if (it.tile.blank) it.blankLetter else it.tile.letter, it.tile.blank)
    }

    /** Puts every tile placed this turn back in the rack. */
    fun recall() {
        pieces.filter { it.cell >= 0 }.forEach { startMove(it); it.cell = -1; it.blankLetter = -1 }
        onPlacementsChanged?.invoke()
        startTicker()
    }

    fun shuffleRack() {
        recall()
        val shuffled = pieces.shuffled()
        pieces.forEach { startMove(it) }
        pieces.clear(); pieces.addAll(shuffled)
        startTicker()
    }

    /** Rack tiles, in order, for the swap picker. */
    fun rackTiles(): List<Tile> = pieces.map { it.tile }

    private fun startMove(p: Piece) {
        p.fromX = p.drawX; p.fromY = p.drawY; p.animStart = SystemClock.uptimeMillis()
    }

    private fun animating(): Boolean {
        val now = SystemClock.uptimeMillis()
        return pieces.any { now - it.animStart < MOVE_MS } || highlight.values.any { now - it < POP_MS }
    }

    /** Redraws; while something moves, onDraw asks for the next frame itself. */
    private fun startTicker() = invalidate()

    /** False when the phone has animations turned off: everything is shown in place at once. */
    private fun animationsOn() = ValueAnimator.areAnimatorsEnabled()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (preview) { setMeasuredDimension(w, w); return }
        val hSpec = MeasureSpec.getSize(heightMeasureSpec)
        val board = w.toFloat()
        val rackH = board / WordGame.RACK * 1.0f + 24 * density
        val want = (board + rackH).toInt()
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) want else min(want, hSpec)
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val pad = 4 * density
        if (preview) {
            cell = (min(w, h) - 2 * pad) / WordBoard.SIZE
            boardLeft = (w - cell * WordBoard.SIZE) / 2f; boardTop = pad
            rackTop = h.toFloat() + 100 * density; rackCell = 0f; rackLeft = 0f
            return
        }
        val rackRow = min(w / (WordGame.RACK + 0.6f), 64 * density)
        val boardSize = min(w - 2 * pad, h - rackRow - 28 * density)
        cell = boardSize / WordBoard.SIZE
        boardLeft = (w - boardSize) / 2f
        boardTop = pad
        rackCell = rackRow
        rackTop = boardTop + boardSize + 16 * density
        rackLeft = (w - rackCell * WordGame.RACK) / 2f
    }

    private fun cellRect(index: Int, out: RectF) {
        val r = index / WordBoard.SIZE
        val c = index % WordBoard.SIZE
        out.set(boardLeft + c * cell, boardTop + r * cell, boardLeft + (c + 1) * cell, boardTop + (r + 1) * cell)
    }

    private fun rackSlotX(slot: Int) = rackLeft + slot * rackCell

    override fun onDraw(canvas: Canvas) {
        val g = game
        if (g == null) { if (preview) drawEmptyBoard(canvas); return }
        val animate = animationsOn()
        // With animations off, draw as if every animation had already finished.
        val now = if (animate) SystemClock.uptimeMillis() else Long.MAX_VALUE / 2
        if (animate && animating()) postInvalidateOnAnimation()
        // Board background
        cellPaint.color = colBoard
        rect.set(boardLeft - 2 * density, boardTop - 2 * density, boardLeft + cell * WordBoard.SIZE + 2 * density, boardTop + cell * WordBoard.SIZE + 2 * density)
        canvas.drawRoundRect(rect, 8 * density, 8 * density, cellPaint)
        val gap = max(1f, cell * 0.06f)
        labelPaint.textSize = cell * 0.30f
        for (i in 0 until WordBoard.SIZE * WordBoard.SIZE) {
            cellRect(i, rect)
            rect.inset(gap / 2, gap / 2)
            val b = WordBoard.bonus(i / WordBoard.SIZE, i % WordBoard.SIZE)
            cellPaint.color = when (b) {
                Bonus.TRIPLE_WORD -> colTW
                Bonus.DOUBLE_WORD -> colDW
                Bonus.TRIPLE_LETTER -> colTL
                Bonus.DOUBLE_LETTER -> colDL
                else -> colEmpty
            }
            canvas.drawRoundRect(rect, cell * 0.16f, cell * 0.16f, cellPaint)
            val label = when (b) {
                Bonus.TRIPLE_WORD -> "W×3"
                Bonus.DOUBLE_WORD -> "W×2"
                Bonus.TRIPLE_LETTER -> "L×3"
                Bonus.DOUBLE_LETTER -> "L×2"
                else -> null
            }
            if (preview) continue
            if (label != null) {
                labelPaint.color = Color.WHITE
                canvas.drawText(label, rect.centerX(), rect.centerY() + labelPaint.textSize * 0.36f, labelPaint)
            } else if (b == Bonus.START) {
                drawPaw(canvas, rect.centerX(), rect.centerY(), cell * 0.36f)
            }
        }
        // Tiles already on the board
        for (i in 0 until WordBoard.SIZE * WordBoard.SIZE) {
            val t = g.board[i] ?: continue
            cellRect(i, rect)
            rect.inset(gap / 2, gap / 2)
            var scale = 1f
            highlight[i]?.let { start ->
                val k = ((now - start).toFloat() / POP_MS).coerceIn(0f, 1f)
                scale = if (now < start) 0f else OVERSHOOT.getInterpolation(k)
            }
            if (scale <= 0f) continue
            val glow = highlight.containsKey(i)
            drawTile(canvas, rect, scale, t.letter, t.blank, g.value(t), if (glow) colTilePending else colTile, glow)
        }
        if (preview) return
        // Rack shelf
        cellPaint.color = colRackShelf
        rect.set(rackLeft - 8 * density, rackTop - 6 * density, rackLeft + rackCell * WordGame.RACK + 8 * density, rackTop + rackCell + 6 * density)
        canvas.drawRoundRect(rect, 12 * density, 12 * density, cellPaint)
        // My tiles: placed this turn, then the rack
        var slot = 0
        for (p in pieces) {
            val targetX: Float
            val targetY: Float
            val size: Float
            if (p === dragging) {
                size = max(cell * 1.6f, rackCell * 0.9f)
                targetX = dragX - size / 2; targetY = dragY - size * 1.2f
            } else if (p.cell >= 0) {
                cellRect(p.cell, rect); size = cell - gap
                targetX = rect.left + gap / 2; targetY = rect.top + gap / 2
            } else {
                size = rackCell * 0.9f
                targetX = rackSlotX(slot) + rackCell * 0.05f; targetY = rackTop + rackCell * 0.05f
                slot++
            }
            var x = targetX
            var y = targetY
            val t = now - p.animStart
            if (p !== dragging && t in 0 until MOVE_MS) {
                val k = EASE.getInterpolation(t.toFloat() / MOVE_MS)
                val fx = if (p.fromX.isNaN()) targetX else p.fromX
                val fy = if (p.fromY.isNaN()) targetY + rackCell else p.fromY
                x = fx + (targetX - fx) * k; y = fy + (targetY - fy) * k
            } else if (p !== dragging && t < 0 && p.fromX.isNaN()) {
                continue // not shown yet: waits to slide in
            }
            p.drawX = x; p.drawY = y
            rect.set(x, y, x + size, y + size)
            val letter = if (p.tile.blank) p.blankLetter else p.tile.letter
            drawTile(canvas, rect, 1f, letter, p.tile.blank, g.value(p.tile), if (p.cell >= 0) colTilePending else colTile, p.cell >= 0 || p === dragging)
        }
    }

    private fun drawEmptyBoard(canvas: Canvas) {
        val gap = max(1f, cell * 0.06f)
        for (i in 0 until WordBoard.SIZE * WordBoard.SIZE) {
            cellRect(i, rect); rect.inset(gap / 2, gap / 2)
            cellPaint.color = squareColor(WordBoard.bonus(i / WordBoard.SIZE, i % WordBoard.SIZE))
            canvas.drawRoundRect(rect, cell * 0.16f, cell * 0.16f, cellPaint)
        }
    }

    private fun squareColor(b: Bonus) = when (b) {
        Bonus.TRIPLE_WORD -> colTW
        Bonus.DOUBLE_WORD -> colDW
        Bonus.TRIPLE_LETTER -> colTL
        Bonus.DOUBLE_LETTER -> colDL
        Bonus.START -> colAccent
        else -> colEmpty
    }

    private fun drawTile(canvas: Canvas, r: RectF, scale: Float, letter: Int, blank: Boolean, value: Int, fill: Int, ring: Boolean) {
        val g = game ?: return
        val cx = r.centerX(); val cy = r.centerY()
        val half = r.width() / 2 * scale
        val box = RectF(cx - half, cy - half, cx + half, cy + half)
        val radius = box.width() * 0.18f
        tileEdge.color = colTileEdge
        canvas.drawRoundRect(box.left, box.top + box.height() * 0.06f, box.right, box.bottom + box.height() * 0.04f, radius, radius, tileEdge)
        tilePaint.color = fill
        canvas.drawRoundRect(box, radius, radius, tilePaint)
        if (ring) {
            outline.color = colAccent; outline.strokeWidth = max(1.5f * density, box.width() * 0.06f)
            canvas.drawRoundRect(box, radius, radius, outline)
        }
        letterPaint.color = if (blank) colAccent else colTileText
        letterPaint.textSize = box.height() * 0.58f
        val ch = if (letter >= 0) g.language.letter(letter).uppercaseChar().toString() else ""
        canvas.drawText(ch, cx - box.width() * 0.06f, cy + letterPaint.textSize * 0.36f, letterPaint)
        if (!blank) {
            valuePaint.color = colTileText
            valuePaint.textSize = box.height() * 0.26f
            canvas.drawText(value.toString(), box.right - box.width() * 0.09f, box.bottom - box.height() * 0.10f, valuePaint)
        }
    }

    /** Pug's paw print on the start square. */
    private fun drawPaw(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        cellPaint.color = colAccent
        canvas.drawOval(cx - s * 0.55f, cy - s * 0.05f, cx + s * 0.55f, cy + s * 0.75f, cellPaint)
        val toes = listOf(-0.62f to -0.28f, -0.22f to -0.62f, 0.22f to -0.62f, 0.62f to -0.28f)
        for ((dx, dy) in toes) canvas.drawCircle(cx + dx * s, cy + dy * s, s * 0.22f, cellPaint)
    }

    private fun boardCellAt(x: Float, y: Float): Int {
        val c = ((x - boardLeft) / cell).toInt()
        val r = ((y - boardTop) / cell).toInt()
        if (x < boardLeft || y < boardTop || !WordBoard.inside(r, c)) return -1
        return r * WordBoard.SIZE + c
    }

    private fun pieceAt(x: Float, y: Float): Piece? {
        val c = boardCellAt(x, y)
        if (c >= 0) return pieces.firstOrNull { it.cell == c }
        if (y >= rackTop - 8 * density && y <= rackTop + rackCell + 8 * density) {
            val slot = ((x - rackLeft) / rackCell).toInt()
            val inRack = pieces.filter { it.cell < 0 }
            return inRack.getOrNull(slot)
        }
        return null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val g = game ?: return false
        if (preview) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val p = pieceAt(e.x, e.y) ?: return false
                dragging = p; downX = e.x; downY = e.y; dragX = e.x; dragY = e.y; moved = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val p = dragging ?: return false
                dragX = e.x; dragY = e.y
                if (!moved && (Math.abs(e.x - downX) > 6 * density || Math.abs(e.y - downY) > 6 * density)) {
                    moved = true
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                // Reorder inside the rack while dragging over it.
                if (p.cell < 0 && e.y > rackTop - 8 * density) {
                    val inRack = pieces.filter { it.cell < 0 }
                    val target = ((e.x - rackLeft) / rackCell).toInt().coerceIn(0, inRack.size - 1)
                    val from = inRack.indexOf(p)
                    if (target != from && from >= 0) {
                        inRack.forEach { if (it !== p) startMove(it) }
                        val other = inRack[target]
                        pieces.remove(p)
                        val at = pieces.indexOf(other)
                        pieces.add(if (target > from) at + 1 else at, p)
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val p = dragging ?: return false
                dragging = null
                startMove(p)
                if (!moved) {
                    // A tap on a tile placed this turn sends it back to the rack.
                    if (p.cell >= 0) { p.cell = -1; p.blankLetter = -1; onPlacementsChanged?.invoke() }
                } else {
                    val target = boardCellAt(e.x, e.y - max(cell * 1.6f, rackCell * 0.9f) * 0.7f)
                    val free = target >= 0 && g.board[target] == null && pieces.none { it !== p && it.cell == target }
                    if (canPlay && free && e.actionMasked == MotionEvent.ACTION_UP) {
                        val wasBlankLetter = p.blankLetter
                        p.cell = target
                        if (p.tile.blank && wasBlankLetter < 0) {
                            val pick = onPickBlankLetter
                            if (pick == null) { p.cell = -1 } else pick { letter ->
                                if (letter < 0) { startMove(p); p.cell = -1 } else p.blankLetter = letter
                                onPlacementsChanged?.invoke(); startTicker()
                            }
                        }
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    } else if (e.y > rackTop - 8 * density) {
                        p.cell = -1; p.blankLetter = -1
                    }
                    onPlacementsChanged?.invoke()
                }
                startTicker()
                return true
            }
        }
        return false
    }

    companion object {
        private const val MOVE_MS = 220L
        private const val POP_MS = 380L
        private val EASE = DecelerateInterpolator(1.6f)
        private val OVERSHOOT = OvershootInterpolator(2.2f)
    }
}
