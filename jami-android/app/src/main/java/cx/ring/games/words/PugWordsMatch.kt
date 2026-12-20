/*
 *  Pug Words: one game between this phone and a contact.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.words

import android.content.Context
import android.content.Intent
import cx.ring.R
import net.jami.games.words.WordGame

/** What the game screen needs from a game: its state, and a way to send moves. */
abstract class PugWordsMatch {
    /** The game rebuilt from all its moves, or null while it is still loading or not accepted. */
    abstract val game: WordGame?
    abstract val mySeat: Int
    abstract val myTurn: Boolean
    abstract val opponentName: String

    abstract fun send(move: String)
    abstract fun resign()

    /** Calls [listener] whenever the game changes, until closed. */
    abstract fun observe(listener: () -> Unit): AutoCloseable

    fun endText(context: Context): String {
        val g = game ?: return ""
        val me = g.scores[mySeat]
        val them = g.scores[1 - mySeat]
        return when {
            g.resigned == mySeat -> context.getString(R.string.pugwords_you_resigned)
            g.resigned >= 0 -> context.getString(R.string.pugwords_they_resigned, opponentName)
            g.winner() == mySeat -> context.getString(R.string.pugwords_won, me, them)
            g.winner() == -1 -> context.getString(R.string.pugwords_tie, me, them)
            else -> context.getString(R.string.pugwords_lost, me, them)
        }
    }
}

object PugWordsMatches {
    fun open(context: Context, intent: Intent): PugWordsMatch? = null
}
