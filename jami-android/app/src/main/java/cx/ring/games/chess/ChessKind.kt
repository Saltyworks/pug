/*
 *  Pug chess as a chat game.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.chess

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.games.GameKindWithScreen
import cx.ring.games.GameStore
import net.jami.games.Chess
import net.jami.games.ChessEngine
import net.jami.games.GameSession
import net.jami.games.GameSetup
import net.jami.games.TurnEngine

object ChessKind : GameKindWithScreen {
    override val id = ChessEngine.KIND
    override val nameRes = R.string.pug_chess_name
    override val iconRes = R.drawable.pug_chess_game_icon

    override fun engineFor(setup: GameSetup): TurnEngine = ChessEngine.engineFor(setup)

    /** True if I have (or, before the game starts, will have) white. */
    fun iAmWhite(session: GameSession): Boolean {
        val seat = session.mySeat
        val e = session.engineOrNull as? ChessEngine
        if (e != null && seat >= 0) return e.isWhite(seat)
        val inviterWhite = session.inviteArg != "b"
        return if (session.inviterIsMe) inviterWhite else !inviterWhite
    }

    override fun chooseOptions(activity: Activity, group: Boolean, invite: (String) -> Unit) {
        val labels = arrayOf(
            activity.getString(R.string.pug_chess_play_white),
            activity.getString(R.string.pug_chess_play_black),
            activity.getString(R.string.pug_chess_play_random))
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pug_chess_new_game)
            .setItems(labels) { _, which ->
                invite(when (which) {
                    0 -> "w"
                    1 -> "b"
                    else -> if (java.security.SecureRandom().nextBoolean()) "w" else "b"
                })
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun intent(context: Context, ref: GameStore.GameRef): Intent =
        Intent(context, ChessActivity::class.java)
            .putExtra(ChessActivity.EXTRA_ACCOUNT, ref.accountId)
            .putExtra(ChessActivity.EXTRA_CONVERSATION, ref.conversationUri)
            .putExtra(ChessActivity.EXTRA_GAME, ref.gameId)

    override fun createPreview(context: Context): View = ChessBoardView(context).apply { preview = true }

    override fun bindPreview(view: View, session: GameSession) {
        val board = view as? ChessBoardView ?: return
        board.flipped = !iAmWhite(session)
        val game = (session.engineOrNull as? ChessEngine)?.game
        if (game == null) board.setPosition(Chess.Position.start(), null)
        else board.setPosition(game.position, game.moves.lastOrNull())
    }

    override fun moveText(context: Context, session: GameSession, arg: String): String {
        val pos = (session.engine as ChessEngine).game.position
        val move = Chess.Move.fromUci(arg)?.let { pos.findLegal(it) }
        val san = move?.let { pos.san(it) } ?: arg
        return context.getString(R.string.pug_chess_msg_move, san)
    }

    override fun detailText(context: Context, session: GameSession): String? {
        val colour = context.getString(if (iAmWhite(session)) R.string.pug_chess_you_white else R.string.pug_chess_you_black)
        val game = (session.engineOrNull as? ChessEngine)?.game ?: return colour
        val last = game.sans.lastOrNull() ?: return colour
        val moveNo = (game.ply + 1) / 2
        return context.getString(R.string.pug_chess_last_move, moveNo, last)
    }

    override fun reasonText(context: Context, reason: String): String? = when (reason) {
        "checkmate" -> context.getString(R.string.pug_chess_reason_checkmate)
        "stalemate" -> context.getString(R.string.pug_chess_reason_stalemate)
        "insufficient" -> context.getString(R.string.pug_chess_reason_insufficient)
        "repetition" -> context.getString(R.string.pug_chess_reason_repetition)
        "fifty_moves" -> context.getString(R.string.pug_chess_reason_fifty)
        else -> null
    }
}
