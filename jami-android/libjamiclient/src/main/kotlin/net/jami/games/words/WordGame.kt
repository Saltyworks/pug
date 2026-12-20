/*
 *  Pug Words: rules, scoring and the tile bag.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games.words

import java.util.Random

/** A tile on the board or in a rack. [letter] is the letter index; a blank keeps its chosen letter. */
data class Tile(val letter: Int, val blank: Boolean)

/** A tile the player puts down this turn. For a blank, [letter] is the letter it stands for. */
data class Placement(val row: Int, val col: Int, val letter: Int, val blank: Boolean)

/** What a set of placements would do. */
data class PlayCheck(
    val error: Error?,
    val score: Int = 0,
    val words: List<String> = emptyList(),
    val badWords: List<String> = emptyList(),
) {
    enum class Error { NOTHING_PLACED, NOT_IN_RACK, OCCUPIED, NOT_IN_LINE, GAP, NOT_CONNECTED, MISSES_START, TOO_SHORT, UNKNOWN_WORD }
    val ok get() = error == null
}

/**
 * The whole state of one game of Pug Words. Both phones build it from the same seed and the
 * same moves, so they always agree on the bag, the racks and the scores.
 *
 * The screen checks words with [check] before a play is sent; [tryMove] then checks only
 * the placing rules.
 *
 * Move text: "p" pass, "x" + rack letters to swap ("x3.17.b", b = blank), or "w" + placements
 * "row.col.letter" joined by "," with a trailing "b" on blanks ("w7.7.4,7.8.0b").
 */
class WordGame(val language: WordLanguage, seed: Long, private val dictionary: WordDictionary?) {
    val board = arrayOfNulls<Tile>(WordBoard.SIZE * WordBoard.SIZE)
    val racks = arrayOf(ArrayList<Tile>(), ArrayList<Tile>())
    val scores = IntArray(2)
    private val bag = ArrayList<Tile>()
    private val random = Random(seed)

    /** Moves played so far. */
    var ply = 0
        private set
    var scorelessTurns = 0
        private set
    var finished = false
        private set
    /** Who emptied their rack to end the game, if anyone. */
    var wentOut = -1
        private set
    val history = ArrayList<Played>()

    data class Played(val seat: Int, val kind: Char, val words: List<String>, val score: Int, val placements: List<Placement>)

    val seatToMove get() = ply % 2
    val bagSize get() = bag.size

    init {
        language.counts.forEachIndexed { letter, n -> repeat(n) { bag.add(Tile(letter, false)) } }
        repeat(WordLanguage.BLANKS) { bag.add(Tile(-1, true)) }
        bag.shuffle(random)
        for (seat in 0..1) draw(seat)
    }

    fun tileAt(row: Int, col: Int): Tile? = board[row * WordBoard.SIZE + col]

    private fun draw(seat: Int) {
        val rack = racks[seat]
        while (rack.size < RACK && bag.isNotEmpty()) rack.add(bag.removeAt(bag.size - 1))
    }

    fun value(tile: Tile) = if (tile.blank) 0 else language.values[tile.letter]

    /**
     * Checks a play for the player to move, without changing anything. [useDictionary] false
     * skips the word list and checks only the placing rules.
     */
    fun check(placements: List<Placement>, seat: Int = seatToMove, useDictionary: Boolean = true): PlayCheck {
        if (placements.isEmpty()) return PlayCheck(PlayCheck.Error.NOTHING_PLACED)
        // Tiles must come from the rack.
        val rack = racks[seat].toMutableList()
        for (p in placements) {
            if (!WordBoard.inside(p.row, p.col) || p.letter !in 0 until language.size) return PlayCheck(PlayCheck.Error.NOT_IN_RACK)
            val idx = rack.indexOfFirst { if (p.blank) it.blank else !it.blank && it.letter == p.letter }
            if (idx < 0) return PlayCheck(PlayCheck.Error.NOT_IN_RACK)
            rack.removeAt(idx)
        }
        if (placements.distinctBy { it.row * WordBoard.SIZE + it.col }.size != placements.size) return PlayCheck(PlayCheck.Error.OCCUPIED)
        if (placements.any { tileAt(it.row, it.col) != null }) return PlayCheck(PlayCheck.Error.OCCUPIED)
        val sameRow = placements.all { it.row == placements[0].row }
        val sameCol = placements.all { it.col == placements[0].col }
        if (!sameRow && !sameCol) return PlayCheck(PlayCheck.Error.NOT_IN_LINE)
        val placed = HashMap<Int, Placement>()
        placements.forEach { placed[it.row * WordBoard.SIZE + it.col] = it }
        fun at(r: Int, c: Int): Tile? {
            if (!WordBoard.inside(r, c)) return null
            placed[r * WordBoard.SIZE + c]?.let { return Tile(it.letter, it.blank) }
            return tileAt(r, c)
        }
        // Horizontal if all on one row and (more than one tile, or the single tile touches a row neighbour).
        val horizontal = if (placements.size > 1) sameRow else {
            val p = placements[0]
            at(p.row, p.col - 1) != null || at(p.row, p.col + 1) != null || (at(p.row - 1, p.col) == null && at(p.row + 1, p.col) == null)
        }
        val dr = if (horizontal) 0 else 1
        val dc = if (horizontal) 1 else 0
        // No gaps between the first and last new tile.
        val first = placements.minByOrNull { it.row + it.col }!!
        val last = placements.maxByOrNull { it.row + it.col }!!
        run {
            var r = first.row; var c = first.col
            while (r != last.row || c != last.col) {
                if (at(r, c) == null) return PlayCheck(PlayCheck.Error.GAP)
                r += dr; c += dc
            }
        }
        val boardEmpty = board.all { it == null }
        if (boardEmpty) {
            if (placements.none { it.row == WordBoard.CENTER && it.col == WordBoard.CENTER }) return PlayCheck(PlayCheck.Error.MISSES_START)
        } else {
            val touches = placements.any { p ->
                listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1).any { (a, b) ->
                    WordBoard.inside(p.row + a, p.col + b) && tileAt(p.row + a, p.col + b) != null
                }
            }
            if (!touches) return PlayCheck(PlayCheck.Error.NOT_CONNECTED)
        }
        // Collect the words: the main line, then one cross word per new tile.
        val words = ArrayList<Pair<IntArray, Int>>()
        fun wordThrough(r0: Int, c0: Int, wr: Int, wc: Int): Pair<IntArray, Int>? {
            var r = r0; var c = c0
            while (at(r - wr, c - wc) != null) { r -= wr; c -= wc }
            val letters = ArrayList<Int>()
            var sum = 0; var mult = 1
            while (true) {
                val t = at(r, c) ?: break
                letters.add(t.letter)
                var v = value(t)
                if (placed.containsKey(r * WordBoard.SIZE + c)) {
                    val b = WordBoard.bonus(r, c)
                    v *= b.letterMultiplier
                    mult *= b.wordMultiplier
                }
                sum += v
                r += wr; c += wc
            }
            if (letters.size < 2) return null
            return letters.toIntArray() to sum * mult
        }
        wordThrough(first.row, first.col, dr, dc)?.let { words.add(it) }
        for (p in placements) wordThrough(p.row, p.col, dc, dr)?.let { words.add(it) }
        if (words.isEmpty()) return PlayCheck(PlayCheck.Error.TOO_SHORT)
        var score = words.sumOf { it.second }
        if (placements.size == RACK) score += BINGO
        val names = words.map { language.decode(it.first) }
        val bad = if (dictionary == null || !useDictionary) emptyList() else words.filter { !dictionary.contains(it.first) }.map { language.decode(it.first) }
        if (bad.isNotEmpty()) return PlayCheck(PlayCheck.Error.UNKNOWN_WORD, score, names, bad)
        return PlayCheck(null, score, names)
    }

    /** Plays a move text for the player to move. Returns false, changing nothing, if it isn't allowed. */
    fun tryMove(move: String): Boolean {
        if (finished || move.isEmpty()) return false
        val seat = seatToMove
        when (move[0]) {
            'p' -> {
                if (move.length != 1) return false
                history.add(Played(seat, 'p', emptyList(), 0, emptyList()))
                scoreless()
            }
            'x' -> {
                if (bag.size < RACK) return false
                val wanted = parseRackLetters(move.substring(1)) ?: return false
                if (wanted.isEmpty()) return false
                val rack = racks[seat]
                val copy = rack.toMutableList()
                val out = ArrayList<Tile>()
                for (w in wanted) {
                    val i = copy.indexOfFirst { if (w < 0) it.blank else !it.blank && it.letter == w }
                    if (i < 0) return false
                    out.add(copy.removeAt(i))
                }
                rack.clear(); rack.addAll(copy)
                draw(seat)
                bag.addAll(out.map { if (it.blank) Tile(-1, true) else it })
                bag.shuffle(random)
                history.add(Played(seat, 'x', emptyList(), 0, emptyList()))
                scoreless()
            }
            'w' -> {
                val placements = parsePlacements(move.substring(1)) ?: return false
                // Words were checked on the phone that played them. Replaying doesn't check them
                // again, so a game goes on the same way after either player gets a newer word list.
                val result = check(placements, seat, useDictionary = false)
                if (!result.ok) return false
                val rack = racks[seat]
                for (p in placements) {
                    rack.removeAt(rack.indexOfFirst { if (p.blank) it.blank else !it.blank && it.letter == p.letter })
                    board[p.row * WordBoard.SIZE + p.col] = Tile(p.letter, p.blank)
                }
                scores[seat] += result.score
                history.add(Played(seat, 'w', result.words, result.score, placements))
                scorelessTurns = 0
                draw(seat)
                ply++
                if (rack.isEmpty() && bag.isEmpty()) finish(seat)
                return true
            }
            else -> return false
        }
        ply++
        if (scorelessTurns >= SCORELESS_LIMIT) finish(-1)
        return true
    }

    private fun scoreless() { scorelessTurns++ }

    private fun finish(outSeat: Int) {
        finished = true
        wentOut = outSeat
        val left = IntArray(2) { s -> racks[s].sumOf { value(it) } }
        for (s in 0..1) scores[s] -= left[s]
        if (outSeat >= 0) scores[outSeat] += left[1 - outSeat]
    }

    /** 0 or 1 for the winner, -1 for a tie, null while the game goes on. */
    fun winner(): Int? {
        if (!finished) return null
        return when {
            scores[0] > scores[1] -> 0
            scores[1] > scores[0] -> 1
            else -> -1
        }
    }

    companion object {
        const val RACK = 7
        const val BINGO = 35
        const val SCORELESS_LIMIT = 6

        fun playText(placements: List<Placement>) =
            "w" + placements.joinToString(",") { "${it.row}.${it.col}.${it.letter}" + if (it.blank) "b" else "" }

        fun swapText(tiles: List<Tile>) = "x" + tiles.joinToString(".") { if (it.blank) "b" else it.letter.toString() }

        const val PASS = "p"

        private fun parseRackLetters(s: String): List<Int>? = s.split('.').map {
            if (it == "b") -1 else it.toIntOrNull()?.takeIf { v -> v >= 0 } ?: return null
        }

        fun parsePlacements(s: String): List<Placement>? {
            if (s.isEmpty()) return null
            return s.split(',').map { part ->
                val blank = part.endsWith('b')
                val f = (if (blank) part.dropLast(1) else part).split('.')
                if (f.size != 3) return null
                Placement(f[0].toIntOrNull() ?: return null, f[1].toIntOrNull() ?: return null, f[2].toIntOrNull() ?: return null, blank)
            }.takeIf { it.size <= RACK }
        }
    }
}
