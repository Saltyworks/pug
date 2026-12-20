/*
 *  Ne ljuti se čovječe: rules and dice.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games.ludo

import java.security.MessageDigest

/**
 * The whole state of one game for 2 to 4 players. Every phone builds it from the same seed and
 * the same moves, so they always agree on every roll and every position.
 *
 * Rules (the usual house rules of the game in the region):
 * - A 6 brings a piece out of the base onto its start field and gives another roll.
 * - With a 6, a piece in the base and a free start field, a piece must come out.
 * - A piece on its own start field must move on while pieces are still waiting in the base.
 * - With no piece on the loop, a player gets three tries to roll a 6.
 * - Landing on another colour's piece sends it back to its base. Two pieces of one colour
 *   never share a field.
 * - The finish needs an exact roll and pieces don't jump over each other inside it.
 * - The first player with all four pieces home wins.
 *
 * Rolls aren't sent over the wire: roll number n is taken from SHA-256 of the seed and n. The
 * seed mixes a part from every player, so no phone alone decides the dice. A turn with no
 * possible move passes by itself, so only real choices travel as moves.
 *
 * Move text: the piece number "0".."3".
 */
class LudoGame(val players: Int, val seed: String) {
    init { require(players in 2..4) }

    /** The board colour of each player. */
    val colours: IntArray = LudoBoard.coloursFor(players)
    /** positions[player][piece], see [LudoBoard]. */
    val positions = Array(players) { IntArray(LudoBoard.PIECES) { LudoBoard.BASE } }
    val resigned = BooleanArray(players)

    /** Player whose turn it is. */
    var turn = 0
        private set
    /** The roll waiting for [turn] to pick a piece. 0 when the game is over. */
    var roll = 0
        private set
    /** Pieces [turn] may move with [roll]. */
    var legal: List<Int> = emptyList()
        private set
    /** Moves played so far (ply of the shared game core). */
    var ply = 0
        private set
    var winner = -1
        private set
    val finished get() = winner >= 0

    private var rollCount = 0
    private var triesLeft = 0

    /** Everything that happened, for the board's animations and the log. */
    val log = ArrayList<Step>()

    sealed class Step {
        abstract val player: Int
        /** A roll that left no move, so the turn went on by itself. */
        data class Wasted(override val player: Int, val value: Int) : Step()
        /** [player] rolled [value] and moved [piece] from [from] to [to], sending [captured] home. */
        data class Moved(
            override val player: Int, val value: Int, val piece: Int, val from: Int, val to: Int,
            val captured: List<Pair<Int, Int>>,
        ) : Step()
        data class Resigned(override val player: Int) : Step()
    }

    init {
        triesLeft = triesFor(0)
        advance()
    }

    fun colourOf(player: Int) = colours[player]
    fun piecesHome(player: Int) = positions[player].count { it >= LudoBoard.FINISH_FIRST }

    /** How far a player has got in total, used to place players behind the winner. */
    fun progress(player: Int) = positions[player].sumOf { it + 1 }

    /** Players in finishing order: the winner first, then by progress; resigned players last. */
    fun ranking(): List<Int> = (0 until players).sortedWith(
        compareBy<Int> { if (it == winner) 0 else 1 }
            .thenBy { if (resigned[it]) 1 else 0 }
            .thenByDescending { progress(it) }
    )

    /** Where a piece would land with the current roll, or null if it can't move. */
    fun target(piece: Int): Int? = if (piece in legal) destination(turn, piece, roll) else null

    /** Plays a move for [turn]. Returns false and changes nothing if it isn't allowed. */
    fun tryMove(move: String): Boolean {
        if (finished) return false
        val piece = move.trim().toIntOrNull() ?: return false
        if (piece !in legal) return false
        val player = turn
        val value = roll
        val from = positions[player][piece]
        val to = destination(player, piece, value) ?: return false
        positions[player][piece] = to
        val captured = ArrayList<Pair<Int, Int>>()
        if (to < LudoBoard.LOOP) {
            val cell = LudoBoard.absolute(colours[player], to)
            for (other in 0 until players) {
                if (other == player) continue
                for (p in 0 until LudoBoard.PIECES) {
                    val r = positions[other][p]
                    if (r in 0 until LudoBoard.LOOP && LudoBoard.absolute(colours[other], r) == cell) {
                        positions[other][p] = LudoBoard.BASE
                        captured.add(other to p)
                    }
                }
            }
        }
        log.add(Step.Moved(player, value, piece, from, to, captured))
        ply++
        if (piecesHome(player) == LudoBoard.PIECES) {
            winner = player
            roll = 0
            legal = emptyList()
            return true
        }
        if (value == 6) triesLeft = triesFor(player) else nextPlayer()
        advance()
        return true
    }

    /** [player] leaves the game; the others play on while two or more are left. */
    fun resign(player: Int): Boolean {
        if (finished || player !in 0 until players || resigned[player]) return false
        resigned[player] = true
        positions[player].fill(LudoBoard.BASE)
        log.add(Step.Resigned(player))
        val left = (0 until players).filter { !resigned[it] }
        if (left.size == 1) {
            winner = left[0]
            roll = 0
            legal = emptyList()
            return true
        }
        if (player == turn) {
            nextPlayer()
            advance()
        }
        return true
    }

    /** Rolls for whoever is to play until someone has a choice to make. */
    private fun advance() {
        // A game can't loop for ever: every round of wasted rolls draws new dice, and
        // a 6 always gives a move unless the player's pieces are all stuck.
        var guard = 0
        while (true) {
            val value = dice(rollCount++)
            val moves = movesFor(turn, value)
            if (moves.isNotEmpty()) {
                roll = value
                legal = moves
                return
            }
            log.add(Step.Wasted(turn, value))
            if (value == 6) {
                triesLeft = triesFor(turn)
            } else if (--triesLeft <= 0) {
                nextPlayer()
            }
            if (++guard > 10_000) throw IllegalStateException("no move found")
        }
    }

    private fun nextPlayer() {
        do { turn = (turn + 1) % players } while (resigned[turn])
        triesLeft = triesFor(turn)
    }

    private fun triesFor(player: Int) =
        if (positions[player].none { it in 0 until LudoBoard.LOOP }) 3 else 1

    private fun destination(player: Int, piece: Int, value: Int): Int? {
        val own = positions[player]
        val from = own[piece]
        if (from == LudoBoard.BASE) {
            if (value != 6 || own.any { it == 0 }) return null
            return 0
        }
        val to = from + value
        if (to > LudoBoard.FINISH_LAST) return null
        if (to >= LudoBoard.FINISH_FIRST) {
            // No jumping over own pieces inside the finish.
            for (f in maxOf(from + 1, LudoBoard.FINISH_FIRST)..to) if (own.any { it == f }) return null
            return to
        }
        if (own.any { it == to }) return null
        return to
    }

    /** Pieces [player] may move with [value], after the forced-move rules. */
    fun movesFor(player: Int, value: Int): List<Int> {
        if (resigned[player]) return emptyList()
        val own = positions[player]
        val all = (0 until LudoBoard.PIECES).filter { destination(player, it, value) != null }
        if (all.isEmpty()) return all
        val inBase = own.any { it == LudoBoard.BASE }
        if (value == 6 && inBase) {
            val out = all.filter { own[it] == LudoBoard.BASE }
            if (out.isNotEmpty()) return out
        }
        if (inBase) {
            val onStart = all.filter { own[it] == 0 }
            if (onStart.isNotEmpty()) return onStart
        }
        return all
    }

    /** Roll number [n] of this game, 1..6. */
    fun dice(n: Int): Int {
        var round = 0
        while (true) {
            val hash = MessageDigest.getInstance("SHA-256").digest("$seed|$n|$round".toByteArray())
            for (b in hash) {
                val v = b.toInt() and 0xFF
                if (v < 252) return v % 6 + 1
            }
            round++
        }
    }

    companion object {
        /** Mixes every player's seed part, in seat order, into the game's seed. */
        fun seedOf(parts: List<String>): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(parts.joinToString("|").toByteArray())
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
