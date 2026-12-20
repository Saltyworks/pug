/*
 *  Pug Words: the board.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games.words

/** Kinds of square on the Pug Words board. */
enum class Bonus(val letterMultiplier: Int, val wordMultiplier: Int) {
    NONE(1, 1), DOUBLE_LETTER(2, 1), TRIPLE_LETTER(3, 1), DOUBLE_WORD(1, 2), TRIPLE_WORD(1, 3), START(1, 1)
}

object WordBoard {
    const val SIZE = 15
    const val CENTER = 7

    /**
     * Pug's own pattern, given for one eighth of the board (row <= column, top-left quarter)
     * and mirrored to the rest.
     */
    private val OCTANT = mapOf(
        (0 to 0) to Bonus.TRIPLE_LETTER,
        (0 to 3) to Bonus.TRIPLE_WORD,
        (0 to 7) to Bonus.DOUBLE_LETTER,
        (1 to 1) to Bonus.DOUBLE_WORD,
        (1 to 5) to Bonus.DOUBLE_LETTER,
        (2 to 4) to Bonus.TRIPLE_LETTER,
        (2 to 6) to Bonus.DOUBLE_WORD,
        (3 to 3) to Bonus.DOUBLE_LETTER,
        (3 to 6) to Bonus.DOUBLE_LETTER,
        (4 to 4) to Bonus.DOUBLE_WORD,
        (4 to 7) to Bonus.DOUBLE_LETTER,
        (5 to 5) to Bonus.TRIPLE_LETTER,
        (7 to 7) to Bonus.START,
    )

    private val squares: Array<Bonus> = Array(SIZE * SIZE) { i ->
        var r = i / SIZE
        var c = i % SIZE
        if (r > CENTER) r = SIZE - 1 - r
        if (c > CENTER) c = SIZE - 1 - c
        if (r > c) { val t = r; r = c; c = t }
        OCTANT[r to c] ?: Bonus.NONE
    }

    fun bonus(row: Int, col: Int): Bonus = squares[row * SIZE + col]

    fun inside(row: Int, col: Int) = row in 0 until SIZE && col in 0 until SIZE
}
