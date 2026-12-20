/*
 *  Pug games: the registry of games and what they share.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.application.JamiApplication
import cx.ring.games.chess.ChessKind
import cx.ring.games.ludo.PugLudoKind
import io.reactivex.rxjava3.schedulers.Schedulers
import net.jami.games.GameEvent
import net.jami.games.GameRules
import net.jami.games.GameSession
import net.jami.games.GameWire
import net.jami.model.Conversation
import net.jami.model.interaction.Interaction

/** One game that can be played in a chat. Its [GameRules] say how many play and how moves work. */
interface GameKind : GameRules {
    /** The id carried in every message of this game, such as "chess". */
    val id: String
    @get:StringRes val nameRes: Int
    @get:DrawableRes val iconRes: Int
    /** True if the game can be played in group chats. */
    val groups: Boolean get() = false

    /** Asks for the game's options, if any, then calls [invite] with the invite's arg. [group] is true in group chats. */
    fun chooseOptions(activity: Activity, group: Boolean, invite: (String) -> Unit)

    /** The arg of an accept, such as the accepter's half of a shuffle seed. */
    fun acceptArg(): String = ""

    /** Group games: the event that starts the game before every seat is taken, or null. */
    fun canStartEarly(session: GameSession): Boolean = false

    /** Opens the game's own screen. */
    fun open(context: Context, ref: GameStore.GameRef)

    /** A small picture of the game for its card in the chat. */
    fun createPreview(context: Context): View
    fun bindPreview(view: View, session: GameSession)

    /** The readable text of a move message, for other apps and notifications. */
    fun moveText(context: Context, session: GameSession, arg: String): String

    /** An extra line for the card, such as the score. */
    fun detailText(context: Context, session: GameSession): String? = null

    /** Text for an end reason this game adds, such as "checkmate". */
    fun reasonText(context: Context, reason: String): String? = null
}

object PugGames {
    private const val TAG = "PugGames"

    val kinds: List<GameKind> = listOf(ChessKind, cx.ring.games.words.WordsKind, PugLudoKind)

    fun kind(id: String?): GameKind? = kinds.firstOrNull { it.id == id }

    fun install(context: Context) {
        GameStore.init(context.applicationContext)
        val app = JamiApplication.instance ?: return
        app.mAccountService.incomingSwarmMessages
            .observeOn(Schedulers.io())
            .subscribe({ ingest(it) }) { e -> Log.w(TAG, "Incoming game messages stopped", e) }
    }

    fun conversationUriOf(i: Interaction): String? =
        (i.conversation as? Conversation)?.uri?.uri ?: i.conversationId?.let { "swarm:$it" }

    /** Reads the game event of a chat message, if it carries one. */
    fun ingest(i: Interaction): GameStore.GameRef? {
        val body = i.body ?: return null
        if (!GameWire.isGameMessage(body)) return null
        val account = i.account ?: return null
        val conv = conversationUriOf(i) ?: return null
        val author = i.contact?.uri?.rawRingId ?: ""
        return GameStore.ingest(account, conv, body, !i.isIncoming, i.timestamp, author)
    }

    /** The id of this phone's account, as game events name players. */
    fun myId(accountId: String): String? =
        JamiApplication.instance?.mAccountService?.getAccount(accountId)?.uri?.let { net.jami.model.Uri.fromString(it).rawRingId }

    /** Rebuilds a game's state from its events. */
    fun session(ref: GameStore.GameRef): GameSession? {
        val kind = kind(GameStore.kindOf(ref)) ?: return null
        return GameSession.replay(GameStore.events(ref), kind, myId(ref.accountId))
    }

    fun conversation(ref: GameStore.GameRef): Conversation? = conversation(ref.accountId, ref.conversationUri)

    fun conversation(accountId: String, conversationUri: String): Conversation? {
        val app = JamiApplication.instance ?: return null
        val account = app.mAccountService.getAccount(accountId) ?: return null
        return account.getByUri(conversationUri)
    }

    /** True if games can be started in this chat. */
    fun canPlayIn(conversation: Conversation?, kind: GameKind? = null): Boolean {
        if (conversation == null || !conversation.isSwarm) return false
        val group = conversation.isSwarmGroup()
        return !group || kind?.groups == true || (kind == null && kinds.any { it.groups })
    }

    /** Sends a game event as a chat message, and keeps it here at once. */
    fun send(context: Context, ref: GameStore.GameRef, kind: GameKind, type: String, ply: Int, arg: String, visible: String) {
        val conversation = conversation(ref)
        if (conversation == null) {
            Toast.makeText(context, R.string.pug_game_send_failed, Toast.LENGTH_LONG).show()
            return
        }
        val nonce = GameWire.newId(8)
        val payload = GameWire.Payload(kind.id, ref.gameId, type, ply, arg, nonce)
        GameStore.add(ref.accountId, ref.conversationUri,
            GameEvent(kind.id, ref.gameId, type, ply, arg, nonce, true, System.currentTimeMillis(), myId(ref.accountId) ?: ""))
        val app = JamiApplication.instance ?: return
        app.mConversationFacade.sendTextMessage(conversation, conversation.uri, GameWire.body(visible, payload))
            .subscribe({}) { e ->
                Log.w(TAG, "Unable to send a game message", e)
            }
    }

    /** Shows the game picker for a chat, then sends the invite. */
    fun startGame(activity: Activity, accountId: String, uri: String) {
        val conversation = conversation(accountId, uri)
        val conversationUri = conversation?.uri?.uri ?: uri
        val available = kinds.filter { canPlayIn(conversation, it) }
        if (available.isEmpty()) {
            Toast.makeText(activity, R.string.pug_game_one_to_one, Toast.LENGTH_LONG).show()
            return
        }
        fun begin(kind: GameKind) {
            // One game of a kind at a time in a chat: open the one that is going on.
            val running = GameStore.games(accountId, conversationUri)
                .filter { GameStore.kindOf(it) == kind.id }
                .mapNotNull { ref -> session(ref)?.let { ref to it } }
                .firstOrNull { !it.second.isOver }
            if (running != null) {
                Toast.makeText(activity, R.string.pug_game_already_running, Toast.LENGTH_SHORT).show()
                kind.open(activity, running.first)
                return
            }
            kind.chooseOptions(activity, conversation?.isSwarmGroup() == true) { arg ->
                val ref = GameStore.GameRef(accountId, conversationUri, GameWire.newId())
                send(activity, ref, kind, GameWire.INVITE, 0, arg,
                    activity.getString(R.string.pug_game_msg_invite, activity.getString(kind.nameRes)))
                kind.open(activity, ref)
            }
        }
        if (available.size == 1) { begin(available[0]); return }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pug_game_pick)
            .setItems(available.map { activity.getString(it.nameRes) }.toTypedArray()) { _, which -> begin(available[which]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun accept(context: Context, ref: GameStore.GameRef) {
        val kind = kind(GameStore.kindOf(ref)) ?: return
        send(context, ref, kind, GameWire.ACCEPT, 0, kind.acceptArg(),
            context.getString(R.string.pug_game_msg_accept, context.getString(kind.nameRes)))
    }

    fun decline(context: Context, ref: GameStore.GameRef) {
        val kind = kind(GameStore.kindOf(ref)) ?: return
        send(context, ref, kind, GameWire.DECLINE, 0, "", context.getString(R.string.pug_game_msg_decline))
    }

    fun cancel(context: Context, ref: GameStore.GameRef) {
        val kind = kind(GameStore.kindOf(ref)) ?: return
        send(context, ref, kind, GameWire.CANCEL, 0, "", context.getString(R.string.pug_game_msg_cancel))
    }

    fun resign(context: Context, ref: GameStore.GameRef, session: GameSession) {
        val kind = kind(session.kind) ?: return
        send(context, ref, kind, GameWire.RESIGN, session.ply, "", context.getString(R.string.pug_game_msg_resign))
    }

    fun offerDraw(context: Context, ref: GameStore.GameRef, session: GameSession) {
        val kind = kind(session.kind) ?: return
        send(context, ref, kind, GameWire.DRAW_OFFER, session.ply, "", context.getString(R.string.pug_game_msg_draw_offer))
    }

    fun answerDraw(context: Context, ref: GameStore.GameRef, session: GameSession, accept: Boolean) {
        val kind = kind(session.kind) ?: return
        send(context, ref, kind, if (accept) GameWire.DRAW_ACCEPT else GameWire.DRAW_DECLINE, session.ply, "",
            context.getString(if (accept) R.string.pug_game_msg_draw_accept else R.string.pug_game_msg_draw_decline))
    }

    /** Group games: starts the game with the players seated so far. */
    fun startNow(context: Context, ref: GameStore.GameRef) {
        val kind = kind(GameStore.kindOf(ref)) ?: return
        send(context, ref, kind, GameWire.START, 0, "", context.getString(R.string.pug_game_msg_start, context.getString(kind.nameRes)))
    }

    fun move(context: Context, ref: GameStore.GameRef, session: GameSession, arg: String) {
        val kind = kind(session.kind) ?: return
        send(context, ref, kind, GameWire.MOVE, session.ply, arg, kind.moveText(context, session, arg))
    }

    /** The status line of a game, as shown on its card and in the games list. */
    fun statusText(context: Context, session: GameSession): String {
        val kind = kind(session.kind)
        return when (session.status) {
            GameSession.Status.INVITED -> when {
                session.playerCount.last > 2 -> context.getString(R.string.pug_game_status_joined,
                    session.players.size, session.playerCount.last)
                session.inviterIsMe -> context.getString(R.string.pug_game_status_waiting_accept)
                else -> context.getString(R.string.pug_game_status_invited)
            }
            GameSession.Status.DECLINED -> context.getString(R.string.pug_game_status_declined)
            GameSession.Status.CANCELLED -> context.getString(R.string.pug_game_status_cancelled)
            GameSession.Status.ACTIVE -> when {
                session.drawOfferedByMe == false -> context.getString(R.string.pug_game_status_draw_offered)
                session.isMyTurn -> context.getString(R.string.pug_game_status_your_turn)
                else -> context.getString(R.string.pug_game_status_their_turn)
            }
            GameSession.Status.FINISHED -> {
                val outcome = context.getString(when {
                    session.result == GameSession.Result.I_WON -> R.string.pug_game_result_won
                    session.result == GameSession.Result.DRAW -> R.string.pug_game_result_draw
                    session.mySeat < 0 || session.players.size > 2 -> R.string.pug_game_result_over
                    else -> R.string.pug_game_result_lost
                })
                val reason = session.endReason?.let { r -> kind?.reasonText(context, r) ?: reasonText(context, r) }
                if (reason != null) context.getString(R.string.pug_game_result_with_reason, outcome, reason) else outcome
            }
        }
    }

    private fun reasonText(context: Context, reason: String): String? = when (reason) {
        "resign" -> context.getString(R.string.pug_game_reason_resign)
        "draw_agreed" -> context.getString(R.string.pug_game_reason_draw_agreed)
        else -> null
    }

    /** The screen to open for a chat message that carries a game event, used by notifications. */
    fun intentFor(context: Context, accountId: String, conversationUri: String, body: String?): Intent? {
        val p = GameWire.parse(body) ?: return null
        val kind = kind(p.kind) ?: return null
        if (kind !is GameKindWithScreen) return null
        return kind.intent(context, GameStore.GameRef(accountId, conversationUri, p.gameId))
    }
}

/** A game whose screen is an Activity started by an Intent. */
interface GameKindWithScreen : GameKind {
    fun intent(context: Context, ref: GameStore.GameRef): Intent

    override fun open(context: Context, ref: GameStore.GameRef) {
        val i = intent(context, ref)
        if (context !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    }
}
