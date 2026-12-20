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
import cx.ring.R
import cx.ring.application.JamiApplication
import cx.ring.games.GameStore
import cx.ring.games.PugGames
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import net.jami.games.GameSession
import net.jami.games.words.WordGame
import net.jami.games.words.WordsEngine

/** A game of Pug Words in a chat, rebuilt from the chat's game messages. */
class PugWordsMatch(private val context: Context, val ref: GameStore.GameRef) {
    var session: GameSession? = null
        private set
    val game: WordGame? get() = (session?.engineOrNull as? WordsEngine)?.game
    val mySeat: Int get() = session?.mySeat?.takeIf { it >= 0 } ?: 0
    val myTurn: Boolean get() = session?.isMyTurn == true
    var opponentName: String = context.getString(R.string.pug_game_opponent)
        private set

    fun reload() { session = PugGames.session(ref) }

    fun send(move: String) {
        val s = session ?: return
        if (!s.isMyTurn) return
        PugGames.move(context, ref, s, move)
    }

    fun resign() { session?.let { PugGames.resign(context, ref, it) } }

    /** Calls [listener] on the main thread whenever the game changes, until closed. */
    fun observe(listener: () -> Unit): AutoCloseable {
        val bag = CompositeDisposable()
        bag.add(GameStore.updates
            .filter { it == ref }
            .observeOn(Schedulers.computation())
            .doOnNext { reload() }
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ listener() }) {})
        PugGames.conversation(ref)?.let { c ->
            bag.add(c.sortedHistory
                .subscribeOn(Schedulers.io())
                .subscribe({ list -> list.forEach { PugGames.ingest(it) } }) {})
            JamiApplication.instance?.mContactService?.getLoadedConversation(c)?.let { vm ->
                bag.add(vm.observeOn(AndroidSchedulers.mainThread())
                    .subscribe({ opponentName = it.title; listener() }) {})
            }
        }
        return AutoCloseable { bag.dispose() }
    }

    fun endText(context: Context): String {
        val s = session ?: return ""
        val g = game
        val status = PugGames.statusText(context, s)
        if (g == null) return status
        return status + " · " + context.getString(R.string.pugwords_detail_score, g.scores[mySeat], g.scores[1 - mySeat])
    }
}
