/*
 *  Pug chess rules.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games

/**
 * The rules of chess: legal moves, check, checkmate, stalemate, castling, en passant,
 * promotion, and the automatic draws (insufficient material, threefold repetition and the
 * fifty-move rule).
 *
 * Squares are numbered 0..63: a1 = 0, b1 = 1 ... h8 = 63. Pieces are letters as in FEN:
 * upper case for white (PNBRQK), lower case for black, and '.' for an empty square.
 */
object Chess {
    const val EMPTY = '.'
    const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    private const val WK = 1
    private const val WQ = 2
    private const val BK = 4
    private const val BQ = 8

    fun file(sq: Int) = sq and 7
    fun rank(sq: Int) = sq shr 3
    fun squareName(sq: Int) = "${'a' + file(sq)}${'1' + rank(sq)}"
    fun parseSquare(s: String): Int {
        if (s.length != 2) return -1
        val f = s[0] - 'a'
        val r = s[1] - '1'
        return if (f in 0..7 && r in 0..7) r * 8 + f else -1
    }

    fun isWhite(p: Char) = p in 'A'..'Z'
    fun isBlack(p: Char) = p in 'a'..'z'
    fun colorOf(p: Char): Boolean? = when { isWhite(p) -> true; isBlack(p) -> false; else -> null }

    data class Move(val from: Int, val to: Int, val promotion: Char? = null) {
        /** Long algebraic notation, such as e2e4 or e7e8q. */
        val uci: String get() = squareName(from) + squareName(to) + (promotion?.lowercaseChar()?.toString() ?: "")

        companion object {
            fun fromUci(s: String): Move? {
                if (s.length !in 4..5) return null
                val from = parseSquare(s.substring(0, 2))
                val to = parseSquare(s.substring(2, 4))
                if (from < 0 || to < 0) return null
                val promo = if (s.length == 5) s[4].lowercaseChar().takeIf { it in "qrbn" } ?: return null else null
                return Move(from, to, promo)
            }
        }
    }

    class Position(
        val board: CharArray,
        val whiteToMove: Boolean,
        val castling: Int,
        val epSquare: Int,
        val halfmove: Int,
        val fullmove: Int,
    ) {
        operator fun get(sq: Int) = board[sq]

        fun kingSquare(white: Boolean): Int = board.indexOf(if (white) 'K' else 'k')

        fun inCheck(): Boolean {
            val k = kingSquare(whiteToMove)
            return k >= 0 && isAttacked(k, !whiteToMove)
        }

        /** True if a piece of the given colour attacks the square. */
        fun isAttacked(sq: Int, byWhite: Boolean): Boolean {
            val f = file(sq)
            val r = rank(sq)
            fun at(ff: Int, rr: Int): Char = if (ff in 0..7 && rr in 0..7) board[rr * 8 + ff] else EMPTY
            // Pawns
            val pr = if (byWhite) r - 1 else r + 1
            val pawn = if (byWhite) 'P' else 'p'
            if (at(f - 1, pr) == pawn || at(f + 1, pr) == pawn) return true
            // Knights
            val knight = if (byWhite) 'N' else 'n'
            for ((df, dr) in KNIGHT) if (at(f + df, r + dr) == knight) return true
            // King
            val king = if (byWhite) 'K' else 'k'
            for ((df, dr) in KING) if (at(f + df, r + dr) == king) return true
            // Sliders
            val rook = if (byWhite) 'R' else 'r'
            val bishop = if (byWhite) 'B' else 'b'
            val queen = if (byWhite) 'Q' else 'q'
            for ((df, dr) in ROOK_DIRS) {
                var ff = f + df; var rr = r + dr
                while (ff in 0..7 && rr in 0..7) {
                    val p = board[rr * 8 + ff]
                    if (p != EMPTY) { if (p == rook || p == queen) return true; break }
                    ff += df; rr += dr
                }
            }
            for ((df, dr) in BISHOP_DIRS) {
                var ff = f + df; var rr = r + dr
                while (ff in 0..7 && rr in 0..7) {
                    val p = board[rr * 8 + ff]
                    if (p != EMPTY) { if (p == bishop || p == queen) return true; break }
                    ff += df; rr += dr
                }
            }
            return false
        }

        private fun pseudoMoves(): List<Move> {
            val out = ArrayList<Move>(48)
            val white = whiteToMove
            fun own(p: Char) = if (white) isWhite(p) else isBlack(p)
            fun enemy(p: Char) = if (white) isBlack(p) else isWhite(p)
            for (sq in 0 until 64) {
                val p = board[sq]
                if (p == EMPTY || !own(p)) continue
                val f = file(sq)
                val r = rank(sq)
                when (p.lowercaseChar()) {
                    'p' -> {
                        val dir = if (white) 1 else -1
                        val startRank = if (white) 1 else 6
                        val lastRank = if (white) 7 else 0
                        fun addPawn(to: Int) {
                            if (rank(to) == lastRank) for (pr in "qrbn") out.add(Move(sq, to, pr))
                            else out.add(Move(sq, to))
                        }
                        val one = sq + 8 * dir
                        if (one in 0..63 && board[one] == EMPTY) {
                            addPawn(one)
                            val two = sq + 16 * dir
                            if (r == startRank && board[two] == EMPTY) out.add(Move(sq, two))
                        }
                        for (df in intArrayOf(-1, 1)) {
                            val ff = f + df
                            val rr = r + dir
                            if (ff !in 0..7 || rr !in 0..7) continue
                            val to = rr * 8 + ff
                            if (enemy(board[to]) || to == epSquare) addPawn(to)
                        }
                    }
                    'n' -> for ((df, dr) in KNIGHT) {
                        val ff = f + df; val rr = r + dr
                        if (ff in 0..7 && rr in 0..7 && !own(board[rr * 8 + ff])) out.add(Move(sq, rr * 8 + ff))
                    }
                    'k' -> {
                        for ((df, dr) in KING) {
                            val ff = f + df; val rr = r + dr
                            if (ff in 0..7 && rr in 0..7 && !own(board[rr * 8 + ff])) out.add(Move(sq, rr * 8 + ff))
                        }
                        // Castling: the king may not be in check, pass through or land on an attacked square.
                        val home = if (white) 4 else 60
                        if (sq == home) {
                            val ks = if (white) WK else BK
                            val qs = if (white) WQ else BQ
                            val rookChar = if (white) 'R' else 'r'
                            if (castling and ks != 0 && board[home + 1] == EMPTY && board[home + 2] == EMPTY &&
                                board[home + 3] == rookChar &&
                                !isAttacked(home, !white) && !isAttacked(home + 1, !white) && !isAttacked(home + 2, !white))
                                out.add(Move(home, home + 2))
                            if (castling and qs != 0 && board[home - 1] == EMPTY && board[home - 2] == EMPTY &&
                                board[home - 3] == EMPTY && board[home - 4] == rookChar &&
                                !isAttacked(home, !white) && !isAttacked(home - 1, !white) && !isAttacked(home - 2, !white))
                                out.add(Move(home, home - 2))
                        }
                    }
                    else -> {
                        val dirs = when (p.lowercaseChar()) {
                            'r' -> ROOK_DIRS
                            'b' -> BISHOP_DIRS
                            else -> ROOK_DIRS + BISHOP_DIRS
                        }
                        for ((df, dr) in dirs) {
                            var ff = f + df; var rr = r + dr
                            while (ff in 0..7 && rr in 0..7) {
                                val t = board[rr * 8 + ff]
                                if (own(t)) break
                                out.add(Move(sq, rr * 8 + ff))
                                if (t != EMPTY) break
                                ff += df; rr += dr
                            }
                        }
                    }
                }
            }
            return out
        }

        private var legalCache: List<Move>? = null

        fun legalMoves(): List<Move> = legalCache ?: pseudoMoves().filter { m ->
            val next = applyUnchecked(m)
            val k = next.kingSquare(whiteToMove)
            k >= 0 && !next.isAttacked(k, !whiteToMove)
        }.also { legalCache = it }

        fun legalMovesFrom(sq: Int): List<Move> = legalMoves().filter { it.from == sq }

        /** The legal move matching the given one, filling in a queen promotion if none was given. */
        fun findLegal(move: Move): Move? {
            val candidates = legalMoves().filter { it.from == move.from && it.to == move.to }
            if (candidates.isEmpty()) return null
            if (candidates.size == 1) return candidates[0]
            val promo = move.promotion ?: 'q'
            return candidates.firstOrNull { it.promotion == promo }
        }

        fun isCapture(m: Move): Boolean =
            board[m.to] != EMPTY || (board[m.from].lowercaseChar() == 'p' && m.to == epSquare && file(m.from) != file(m.to))

        fun isCastle(m: Move): Boolean = board[m.from].lowercaseChar() == 'k' && kotlin.math.abs(m.to - m.from) == 2

        fun isEnPassant(m: Move): Boolean =
            board[m.from].lowercaseChar() == 'p' && m.to == epSquare && file(m.from) != file(m.to) && board[m.to] == EMPTY

        /** Plays a move that is known to be legal. */
        fun play(m: Move): Position = applyUnchecked(m)

        private fun applyUnchecked(m: Move): Position {
            val b = board.copyOf()
            val p = b[m.from]
            val white = whiteToMove
            val captured = b[m.to]
            var ep = -1
            var c = castling
            b[m.to] = p
            b[m.from] = EMPTY
            when (p.lowercaseChar()) {
                'p' -> {
                    if (m.to == epSquare && file(m.from) != file(m.to) && captured == EMPTY)
                        b[m.to + if (white) -8 else 8] = EMPTY
                    if (kotlin.math.abs(m.to - m.from) == 16) ep = (m.from + m.to) / 2
                    val promo = m.promotion
                    if (promo != null) b[m.to] = if (white) promo.uppercaseChar() else promo.lowercaseChar()
                    else if (rank(m.to) == 0 || rank(m.to) == 7) b[m.to] = if (white) 'Q' else 'q'
                }
                'k' -> {
                    c = c and (if (white) (WK or WQ) else (BK or BQ)).inv()
                    if (m.to - m.from == 2) { b[m.from + 1] = b[m.from + 3]; b[m.from + 3] = EMPTY }
                    if (m.from - m.to == 2) { b[m.from - 1] = b[m.from - 4]; b[m.from - 4] = EMPTY }
                }
            }
            for (sq in intArrayOf(m.from, m.to)) when (sq) {
                0 -> c = c and WQ.inv()
                7 -> c = c and WK.inv()
                56 -> c = c and BQ.inv()
                63 -> c = c and BK.inv()
            }
            val reset = p.lowercaseChar() == 'p' || captured != EMPTY
            return Position(b, !white, c, ep, if (reset) 0 else halfmove + 1, if (white) fullmove else fullmove + 1)
        }

        /** Standard Algebraic Notation of a legal move, such as Nf3, exd5, O-O or e8=Q+. */
        fun san(m: Move): String {
            val p = board[m.from]
            val sb = StringBuilder()
            if (isCastle(m)) {
                sb.append(if (m.to > m.from) "O-O" else "O-O-O")
            } else {
                val type = p.uppercaseChar()
                val capture = isCapture(m)
                if (type == 'P') {
                    if (capture) sb.append('a' + file(m.from)).append('x')
                    sb.append(squareName(m.to))
                    m.promotion?.let { sb.append('=').append(it.uppercaseChar()) }
                } else {
                    sb.append(type)
                    val others = legalMoves().filter { it.to == m.to && it.from != m.from && board[it.from] == p }
                    if (others.isNotEmpty()) {
                        val sameFile = others.any { file(it.from) == file(m.from) }
                        val sameRank = others.any { rank(it.from) == rank(m.from) }
                        when {
                            !sameFile -> sb.append('a' + file(m.from))
                            !sameRank -> sb.append('1' + rank(m.from))
                            else -> sb.append(squareName(m.from))
                        }
                    }
                    if (capture) sb.append('x')
                    sb.append(squareName(m.to))
                }
            }
            val next = play(m)
            if (next.inCheck()) sb.append(if (next.legalMoves().isEmpty()) '#' else '+')
            return sb.toString()
        }

        /** The part of the position that counts for repetition. */
        fun repetitionKey(): String {
            // The en passant square only counts when a capture there is possible.
            val epUsable = epSquare >= 0 && legalMoves().any { isEnPassant(it) }
            return String(board) + (if (whiteToMove) 'w' else 'b') + castling + (if (epUsable) epSquare else -1)
        }

        fun insufficientMaterial(): Boolean {
            val pieces = ArrayList<Pair<Char, Int>>()
            for (sq in 0 until 64) {
                val p = board[sq]
                if (p == EMPTY || p.lowercaseChar() == 'k') continue
                if (p.lowercaseChar() in "pqr") return false
                pieces.add(p to sq)
            }
            if (pieces.size <= 1) return true // K v K, K+N v K, K+B v K
            // Only bishops, all on squares of the same colour.
            if (pieces.all { it.first.lowercaseChar() == 'b' }) {
                val colours = pieces.map { (file(it.second) + rank(it.second)) % 2 }.toSet()
                return colours.size == 1
            }
            return false
        }

        fun fen(): String {
            val sb = StringBuilder()
            for (r in 7 downTo 0) {
                var empty = 0
                for (f in 0..7) {
                    val p = board[r * 8 + f]
                    if (p == EMPTY) empty++ else { if (empty > 0) { sb.append(empty); empty = 0 }; sb.append(p) }
                }
                if (empty > 0) sb.append(empty)
                if (r > 0) sb.append('/')
            }
            sb.append(if (whiteToMove) " w " else " b ")
            val cs = buildString {
                if (castling and WK != 0) append('K')
                if (castling and WQ != 0) append('Q')
                if (castling and BK != 0) append('k')
                if (castling and BQ != 0) append('q')
            }
            sb.append(cs.ifEmpty { "-" }).append(' ')
            sb.append(if (epSquare >= 0) squareName(epSquare) else "-")
            sb.append(' ').append(halfmove).append(' ').append(fullmove)
            return sb.toString()
        }

        companion object {
            fun start() = fromFen(START_FEN)!!

            fun fromFen(fen: String): Position? {
                val parts = fen.trim().split(Regex("\\s+"))
                if (parts.size < 4) return null
                val b = CharArray(64) { EMPTY }
                val rows = parts[0].split('/')
                if (rows.size != 8) return null
                for ((i, row) in rows.withIndex()) {
                    val r = 7 - i
                    var f = 0
                    for (ch in row) {
                        if (ch.isDigit()) f += ch - '0'
                        else {
                            if (f > 7 || ch.lowercaseChar() !in "pnbrqk") return null
                            b[r * 8 + f] = ch; f++
                        }
                    }
                    if (f != 8) return null
                }
                var c = 0
                if ('K' in parts[2]) c = c or WK
                if ('Q' in parts[2]) c = c or WQ
                if ('k' in parts[2]) c = c or BK
                if ('q' in parts[2]) c = c or BQ
                val ep = if (parts[3] == "-") -1 else parseSquare(parts[3])
                val half = parts.getOrNull(4)?.toIntOrNull() ?: 0
                val full = parts.getOrNull(5)?.toIntOrNull() ?: 1
                return Position(b, parts[1] == "w", c, ep, half, full)
            }
        }
    }

    enum class Outcome { ONGOING, CHECKMATE, STALEMATE, INSUFFICIENT, REPETITION, FIFTY_MOVES }

    /** A game: the start position and the moves played, with the derived status. */
    class Game(val start: Position = Position.start()) {
        private val positions = arrayListOf(start)
        private val moveList = ArrayList<Move>()
        private val sanList = ArrayList<String>()
        private val repetitions = HashMap<String, Int>().apply { put(start.repetitionKey(), 1) }
        var outcome = Outcome.ONGOING
            private set

        val position: Position get() = positions.last()
        val moves: List<Move> get() = moveList
        val sans: List<String> get() = sanList
        val ply: Int get() = moveList.size
        fun positionAt(ply: Int): Position = positions[ply]

        /** Plays a move if it is legal. Returns the move as played, or null. */
        fun play(move: Move): Move? {
            if (outcome != Outcome.ONGOING) return null
            val legal = position.findLegal(move) ?: return null
            sanList.add(position.san(legal))
            val next = position.play(legal)
            positions.add(next)
            moveList.add(legal)
            val key = next.repetitionKey()
            val count = (repetitions[key] ?: 0) + 1
            repetitions[key] = count
            outcome = when {
                next.legalMoves().isEmpty() -> if (next.inCheck()) Outcome.CHECKMATE else Outcome.STALEMATE
                next.insufficientMaterial() -> Outcome.INSUFFICIENT
                count >= 3 -> Outcome.REPETITION
                next.halfmove >= 100 -> Outcome.FIFTY_MOVES
                else -> Outcome.ONGOING
            }
            return legal
        }
    }

    /** Counts the leaf positions to a depth. Used to check the move generator. */
    fun perft(pos: Position, depth: Int): Long {
        if (depth == 0) return 1
        val moves = pos.legalMoves()
        if (depth == 1) return moves.size.toLong()
        var n = 0L
        for (m in moves) n += perft(pos.play(m), depth - 1)
        return n
    }

    private val KNIGHT = listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2)
    private val KING = listOf(1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1, 1 to -1)
    private val ROOK_DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    private val BISHOP_DIRS = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
}
