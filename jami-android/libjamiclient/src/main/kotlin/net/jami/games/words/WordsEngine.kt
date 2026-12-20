/*
 *  Pug Words as a turn game played over chat messages.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games.words

import net.jami.games.GameSetup
import net.jami.games.TurnEngine
import java.security.SecureRandom

/**
 * Invite options: "<language>.<inviter's seed half>", such as "hr.9f3a0c11d2e4b577".
 * The accept carries the other half. The bag is shuffled from both halves together,
 * so neither player alone decides which tiles come out.
 */
class WordsEngine(val game: WordGame) : TurnEngine {
    override val seatToMove: Int get() = game.seatToMove
    override val ply: Int get() = game.ply
    override fun tryMove(arg: String): Boolean = game.tryMove(arg)

    override fun naturalEnd(): TurnEngine.NaturalEnd? {
        if (!game.finished) return null
        val reason = if (game.wentOut >= 0) REASON_OUT else REASON_SCORELESS
        val w = game.winner()
        return TurnEngine.NaturalEnd(if (w == null || w < 0) null else w, reason)
    }

    companion object {
        const val KIND = "words"
        const val REASON_OUT = "out"
        const val REASON_SCORELESS = "scoreless"

        private val random = SecureRandom()

        fun newSeedHalf(): String = java.lang.Long.toHexString(random.nextLong())

        fun inviteArg(language: WordLanguage): String = language.code + "." + newSeedHalf()

        fun languageOf(inviteArg: String): WordLanguage? = WordLanguage.forCode(inviteArg.substringBefore('.'))

        fun seedOf(setup: GameSetup): Long? {
            val a = java.lang.Long.parseUnsignedLong(setup.inviteArg.substringAfter('.', "").ifEmpty { return null }, 16)
            val b = setup.players.getOrNull(1)?.joinArg?.takeIf { it.isNotEmpty() }
                ?.let { runCatching { java.lang.Long.parseUnsignedLong(it, 16) }.getOrNull() } ?: 0L
            return a xor (b * -0x61c8864680b583ebL)
        }

        /** The engine for a game; [dictionary] checks words, or null to accept any word. */
        fun create(setup: GameSetup, dictionary: (WordLanguage) -> WordDictionary?): WordsEngine? {
            if (setup.players.size != 2) return null
            val language = languageOf(setup.inviteArg) ?: return null
            val seed = runCatching { seedOf(setup) }.getOrNull() ?: return null
            return WordsEngine(WordGame(language, seed, dictionary(language)))
        }
    }
}
