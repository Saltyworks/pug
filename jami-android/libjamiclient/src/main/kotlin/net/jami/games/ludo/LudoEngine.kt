/*
 *  Ne ljuti se čovječe as a turn game in a chat.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games.ludo

import net.jami.games.GameRules
import net.jami.games.GameSetup
import net.jami.games.TurnEngine
import java.security.SecureRandom

/**
 * Invite options: "<players>.<seed part>", such as "4.9f2c...". With 3 or 4 seats the inviter
 * may start once two have joined. Each joiner sends their own seed part with their accept, and
 * the dice come from all the parts together.
 */
class LudoEngine(setup: GameSetup) : TurnEngine {
    val game = LudoGame(setup.players.size, LudoGame.seedOf(
        listOf(seedPart(setup.inviteArg)) + setup.players.drop(1).map { it.joinArg }))

    override val seatToMove: Int get() = game.turn
    override val ply: Int get() = game.ply
    override fun tryMove(arg: String): Boolean = game.tryMove(arg)

    override fun naturalEnd(): TurnEngine.NaturalEnd? =
        if (game.finished) TurnEngine.NaturalEnd(game.winner, REASON_HOME, game.ranking()) else null

    override fun removePlayer(seat: Int): Boolean = game.resign(seat) && !game.finished

    companion object : GameRules {
        const val KIND = "ludo"
        const val REASON_HOME = "home"

        fun seats(inviteArg: String): Int = inviteArg.substringBefore('.').toIntOrNull()?.coerceIn(2, 4) ?: 2
        private fun seedPart(inviteArg: String) = inviteArg.substringAfter('.', "")

        fun newSeedPart(): String {
            val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun inviteArg(seats: Int) = "${seats.coerceIn(2, 4)}.${newSeedPart()}"

        override fun playerCount(inviteArg: String): IntRange = 2..seats(inviteArg)

        override fun engineFor(setup: GameSetup): TurnEngine? =
            if (setup.players.size in 2..4) LudoEngine(setup) else null
    }
}
