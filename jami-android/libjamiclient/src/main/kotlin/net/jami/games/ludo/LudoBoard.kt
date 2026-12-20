/*
 *  Ne ljuti se čovječe: the cross-shaped board.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games.ludo

/**
 * The board is an 11 x 11 grid. The loop has 40 fields; each colour has its own start field,
 * four base fields in its corner and four finish fields leading to the middle.
 *
 * A piece's position is counted from its own start field: -1 is the base, 0..39 is the loop
 * (0 = own start field) and 40..43 are its finish fields.
 */
object LudoBoard {
    const val GRID = 11
    const val LOOP = 40
    const val PIECES = 4
    const val BASE = -1
    const val FINISH_FIRST = LOOP
    const val FINISH_LAST = LOOP + PIECES - 1
    const val COLOURS = 4

    data class Cell(val x: Int, val y: Int)

    /** The loop, clockwise, starting at colour 0's start field (left arm). */
    val loop: List<Cell> = listOf(
        Cell(0, 4), Cell(1, 4), Cell(2, 4), Cell(3, 4), Cell(4, 4), Cell(4, 3), Cell(4, 2), Cell(4, 1), Cell(4, 0), Cell(5, 0),
        Cell(6, 0), Cell(6, 1), Cell(6, 2), Cell(6, 3), Cell(6, 4), Cell(7, 4), Cell(8, 4), Cell(9, 4), Cell(10, 4), Cell(10, 5),
        Cell(10, 6), Cell(9, 6), Cell(8, 6), Cell(7, 6), Cell(6, 6), Cell(6, 7), Cell(6, 8), Cell(6, 9), Cell(6, 10), Cell(5, 10),
        Cell(4, 10), Cell(4, 9), Cell(4, 8), Cell(4, 7), Cell(4, 6), Cell(3, 6), Cell(2, 6), Cell(1, 6), Cell(0, 6), Cell(0, 5),
    )

    /** Index in [loop] of each colour's start field. */
    fun startIndex(colour: Int) = colour * 10

    private val finishes: List<List<Cell>> = listOf(
        listOf(Cell(1, 5), Cell(2, 5), Cell(3, 5), Cell(4, 5)),
        listOf(Cell(5, 1), Cell(5, 2), Cell(5, 3), Cell(5, 4)),
        listOf(Cell(9, 5), Cell(8, 5), Cell(7, 5), Cell(6, 5)),
        listOf(Cell(5, 9), Cell(5, 8), Cell(5, 7), Cell(5, 6)),
    )

    private val bases: List<List<Cell>> = listOf(
        listOf(Cell(0, 0), Cell(1, 0), Cell(0, 1), Cell(1, 1)),
        listOf(Cell(9, 0), Cell(10, 0), Cell(9, 1), Cell(10, 1)),
        listOf(Cell(9, 9), Cell(10, 9), Cell(9, 10), Cell(10, 10)),
        listOf(Cell(0, 9), Cell(1, 9), Cell(0, 10), Cell(1, 10)),
    )

    fun baseCell(colour: Int, piece: Int) = bases[colour][piece]
    fun finishCell(colour: Int, slot: Int) = finishes[colour][slot]

    /** Loop index (0..39) of a colour's relative position on the loop. */
    fun absolute(colour: Int, rel: Int) = (startIndex(colour) + rel) % LOOP

    /** Where a piece is drawn. */
    fun cellOf(colour: Int, piece: Int, rel: Int): Cell = when {
        rel == BASE -> baseCell(colour, piece)
        rel >= FINISH_FIRST -> finishCell(colour, rel - FINISH_FIRST)
        else -> loop[absolute(colour, rel)]
    }

    /** The colours used for a number of players: two players sit opposite each other. */
    fun coloursFor(players: Int): IntArray = when (players) {
        2 -> intArrayOf(0, 2)
        3 -> intArrayOf(0, 1, 2)
        4 -> intArrayOf(0, 1, 2, 3)
        else -> throw IllegalArgumentException("2 to 4 players")
    }
}
