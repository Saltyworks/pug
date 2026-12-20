/*
 *  Ne ljuti se čovječe as a chat game.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.ludo

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.games.GameKindWithScreen
import cx.ring.games.GameStore
import cx.ring.games.PugGames
import net.jami.games.GameSession
import net.jami.games.GameSetup
import net.jami.games.GameWire
import net.jami.games.TurnEngine
import net.jami.games.ludo.LudoEngine
import net.jami.games.ludo.LudoGame

object PugLudoKind : GameKindWithScreen {
    override val id = LudoEngine.KIND
    override val nameRes = R.string.pugludo_name
    override val iconRes = R.drawable.pugludo_game_icon
    override val groups = true

    override fun playerCount(inviteArg: String): IntRange = LudoEngine.playerCount(inviteArg)
    override fun engineFor(setup: GameSetup): TurnEngine? = LudoEngine.engineFor(setup)

    override fun chooseOptions(activity: Activity, group: Boolean, invite: (String) -> Unit) {
        // In a chat for two, the game is for two. In a group, ask how many seats.
        if (!group) { invite(LudoEngine.inviteArg(2)); return }
        val counts = intArrayOf(2, 3, 4)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pugludo_players_title)
            .setItems(counts.map { activity.getString(R.string.pugludo_players_n, it) }.toTypedArray()) { _, which ->
                invite(LudoEngine.inviteArg(counts[which]))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun acceptArg(): String = LudoEngine.newSeedPart()

    override fun canStartEarly(session: GameSession): Boolean =
        session.status == GameSession.Status.INVITED && session.inviterIsMe && session.players.size >= 2

    override fun intent(context: Context, ref: GameStore.GameRef): Intent =
        Intent(context, PugLudoActivity::class.java)
            .putExtra(PugLudoActivity.EXTRA_ACCOUNT, ref.accountId)
            .putExtra(PugLudoActivity.EXTRA_CONVERSATION, ref.conversationUri)
            .putExtra(PugLudoActivity.EXTRA_GAME, ref.gameId)

    override fun createPreview(context: Context): View = PugLudoBoardView(context).apply { preview = true }

    override fun bindPreview(view: View, session: GameSession) {
        val board = view as? PugLudoBoardView ?: return
        val game = (session.engineOrNull as? LudoEngine)?.game
        if (game != null) board.show(game, -1)
        else board.showEmpty(LudoEngine.seats(session.inviteArg))
    }

    override fun moveText(context: Context, session: GameSession, arg: String): String =
        context.getString(R.string.pugludo_move_line, context.getString(nameRes))

    override fun detailText(context: Context, session: GameSession): String? {
        val game = (session.engineOrNull as? LudoEngine)?.game ?: return null
        val mine = session.mySeat
        if (mine < 0) return null
        return context.getString(R.string.pugludo_home_count, game.piecesHome(mine))
    }

    override fun reasonText(context: Context, reason: String): String? = when (reason) {
        LudoEngine.REASON_HOME -> context.getString(R.string.pugludo_reason_home)
        else -> null
    }

    /** Starts a new game with the same number of seats in the same chat. */
    fun rematch(activity: Activity, ref: GameStore.GameRef, seats: Int): GameStore.GameRef {
        val next = GameStore.GameRef(ref.accountId, ref.conversationUri, GameWire.newId())
        PugGames.send(activity, next, this, GameWire.INVITE, 0, LudoEngine.inviteArg(seats),
            activity.getString(R.string.pug_game_msg_invite, activity.getString(nameRes)))
        return next
    }

    /** A fresh game for the same players, used to show the board as it was before some moves. */
    fun replayed(session: GameSession, steps: Int): LudoGame? {
        val game = (session.engineOrNull as? LudoEngine)?.game ?: return null
        val copy = LudoGame(game.players, game.seed)
        for (step in game.log) {
            if (copy.log.size >= steps) break
            when (step) {
                is LudoGame.Step.Moved -> copy.tryMove(step.piece.toString())
                is LudoGame.Step.Resigned -> copy.resign(step.player)
                is LudoGame.Step.Wasted -> {}
            }
        }
        return copy
    }
}
