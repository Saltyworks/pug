/*
 *  Pug games: the events of every game, kept on this phone.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games

import android.content.Context
import android.util.Log
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.PublishSubject
import net.jami.games.GameEvent
import net.jami.games.GameWire
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Game events seen in chats, saved in files/pug_games/<account>.json so games resume after a
 * restart and the games list works without loading every chat. The chat itself stays the
 * source of truth: events are added again (and deduplicated) whenever its messages are read.
 */
object GameStore {
    private const val TAG = "PugGames"

    /** A game is named by its account, its conversation and its id. */
    data class GameRef(val accountId: String, val conversationUri: String, val gameId: String) {
        val key get() = "$accountId|$conversationUri|$gameId"
    }

    private class Game(val ref: GameRef, val kind: String) {
        val events = LinkedHashMap<String, GameEvent>()
    }

    private val games = LinkedHashMap<String, Game>()
    private val loadedAccounts = HashSet<String>()
    private lateinit var dir: File
    private val changes = PublishSubject.create<GameRef>()

    /** Emits a game whenever one of its events is added or changed. */
    val updates: Observable<GameRef> get() = changes

    fun init(context: Context) {
        dir = File(context.filesDir, "pug_games").apply { mkdirs() }
    }

    private fun file(accountId: String) = File(dir, accountId.filter { it.isLetterOrDigit() } + ".json")

    private fun ensureLoaded(accountId: String) {
        if (!::dir.isInitialized || !loadedAccounts.add(accountId)) return
        val f = file(accountId)
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ref = GameRef(accountId, o.getString("c"), o.getString("g"))
                val game = Game(ref, o.getString("k"))
                val evs = o.getJSONArray("e")
                for (j in 0 until evs.length()) {
                    val e = evs.getJSONObject(j)
                    val ev = GameEvent(game.kind, ref.gameId, e.getString("t"), e.getInt("p"), e.optString("a"),
                        e.getString("n"), e.getBoolean("m"), e.getLong("ts"), e.optString("u"))
                    game.events[ev.nonce] = ev
                }
                games[ref.key] = game
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read saved games", e)
        }
    }

    private fun save(accountId: String) {
        if (!::dir.isInitialized) return
        val arr = JSONArray()
        for (g in games.values) {
            if (g.ref.accountId != accountId) continue
            val evs = JSONArray()
            for (e in g.events.values) evs.put(JSONObject().put("t", e.type).put("p", e.ply).put("a", e.arg)
                .put("n", e.nonce).put("m", e.fromMe).put("ts", e.timestamp).put("u", e.author))
            arr.put(JSONObject().put("c", g.ref.conversationUri).put("g", g.ref.gameId).put("k", g.kind).put("e", evs))
        }
        try {
            val tmp = File(dir, file(accountId).name + ".tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(file(accountId))
        } catch (e: Exception) {
            Log.w(TAG, "Unable to save games", e)
        }
    }

    /**
     * Adds the event carried by a chat message, if it is one. A message seen again only
     * updates its time to the chat's, so both phones order events the same way.
     * Returns the game's reference when something changed.
     */
    fun ingest(accountId: String, conversationUri: String, body: String?, fromMe: Boolean, timestamp: Long, author: String): GameRef? {
        val p = GameWire.parse(body) ?: return null
        return add(accountId, conversationUri, GameEvent(p.kind, p.gameId, p.type, p.ply, p.arg, p.nonce, fromMe, timestamp, author))
    }

    fun add(accountId: String, conversationUri: String, event: GameEvent): GameRef? {
        val ref = GameRef(accountId, conversationUri, event.gameId)
        val changed = synchronized(this) {
            ensureLoaded(accountId)
            val game = games.getOrPut(ref.key) { Game(ref, event.kind) }
            if (game.kind != event.kind) return null
            val old = game.events[event.nonce]
            // Keep the author this phone first knew if the chat doesn't say.
            val merged = if (old != null && event.author.isEmpty()) event.copy(author = old.author) else event
            if (old == merged) false
            else {
                game.events[event.nonce] = merged
                save(accountId)
                true
            }
        }
        if (changed) changes.onNext(ref)
        return if (changed) ref else null
    }

    fun kindOf(ref: GameRef): String? = synchronized(this) { ensureLoaded(ref.accountId); games[ref.key]?.kind }

    fun events(ref: GameRef): List<GameEvent> = synchronized(this) {
        ensureLoaded(ref.accountId)
        games[ref.key]?.events?.values?.toList().orEmpty()
    }

    /** Every game of an account, or of one conversation. */
    fun games(accountId: String, conversationUri: String? = null): List<GameRef> = synchronized(this) {
        ensureLoaded(accountId)
        games.values.map { it.ref }.filter { it.accountId == accountId && (conversationUri == null || it.conversationUri == conversationUri) }
    }

    /** Forgets the games of a conversation, for example when the chat is deleted. */
    fun forget(accountId: String, conversationUri: String) {
        synchronized(this) {
            ensureLoaded(accountId)
            games.values.removeAll { it.ref.accountId == accountId && it.ref.conversationUri == conversationUri }
            save(accountId)
        }
    }
}
