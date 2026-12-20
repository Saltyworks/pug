/*
 *  Pug games: the game card in a chat.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games

import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import cx.ring.R
import net.jami.games.GameSession
import net.jami.games.GameWire
import net.jami.model.interaction.Interaction

/**
 * Every message of a game is hidden in the chat except the latest one, which shows the game's
 * card: a live preview, whose turn it is, and buttons to answer an invite or open the game.
 * So the card moves down the chat as the game goes on.
 */
object GameCards {
    /** The latest message of each game in a list of messages, by game id. */
    fun latestByGame(interactions: List<Interaction>): Map<String, Interaction> {
        val out = HashMap<String, Interaction>()
        for (i in interactions) {
            if (i.type != Interaction.InteractionType.TEXT) continue
            val p = GameWire.parse(i.body) ?: continue
            val cur = out[p.gameId]
            if (cur == null || i.timestamp >= cur.timestamp) out[p.gameId] = i
        }
        return out
    }

    fun gameIdOf(i: Interaction): String? =
        if (i.type == Interaction.InteractionType.TEXT) GameWire.parse(i.body)?.gameId else null

    fun bind(itemView: View, interaction: Interaction) {
        val context = itemView.context
        val ref = PugGames.ingest(interaction).let {
            val p = GameWire.parse(interaction.body)
            val account = interaction.account
            val conv = PugGames.conversationUriOf(interaction)
            if (p == null || account == null || conv == null) null else GameStore.GameRef(account, conv, p.gameId)
        }
        val card = itemView.findViewById<View>(R.id.game_card) ?: return
        val icon = itemView.findViewById<ImageView>(R.id.game_icon)
        val title = itemView.findViewById<TextView>(R.id.game_title)
        val previewHost = itemView.findViewById<FrameLayout>(R.id.game_preview)
        val status = itemView.findViewById<TextView>(R.id.game_status)
        val detail = itemView.findViewById<TextView>(R.id.game_detail)
        val primary = itemView.findViewById<MaterialButton>(R.id.game_primary)
        val secondary = itemView.findViewById<MaterialButton>(R.id.game_secondary)

        val kind = ref?.let { PugGames.kind(GameStore.kindOf(it)) }
        val session = ref?.let { PugGames.session(it) }
        if (ref == null || kind == null || session == null) {
            // A game this version of Pug doesn't know: show the readable text.
            icon.setImageResource(R.drawable.pug_chess_game_icon)
            title.text = context.getString(R.string.pug_game_unknown)
            status.text = GameWire.visibleText(interaction.body ?: "")
            detail.isVisible = false
            previewHost.removeAllViews()
            primary.isVisible = false
            secondary.isVisible = false
            card.setOnClickListener(null)
            return
        }
        icon.setImageResource(kind.iconRes)
        title.text = context.getString(kind.nameRes)
        val preview = previewHost.getChildAt(0)?.takeIf { it.tag == kind.id } ?: kind.createPreview(context).also {
            it.tag = kind.id
            previewHost.removeAllViews()
            previewHost.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        kind.bindPreview(preview, session)
        status.text = PugGames.statusText(context, session)
        val extra = kind.detailText(context, session)
        detail.isVisible = extra != null
        detail.text = extra
        card.setOnClickListener { kind.open(context, ref) }
        secondary.isVisible = false
        primary.isVisible = true
        when {
            session.waitingForMyAnswer -> {
                primary.text = context.getString(R.string.pug_game_accept)
                primary.setOnClickListener { PugGames.accept(context, ref) }
                secondary.isVisible = true
                secondary.text = context.getString(R.string.pug_game_decline)
                secondary.setOnClickListener { PugGames.decline(context, ref) }
            }
            session.status == GameSession.Status.ACTIVE && session.isMyTurn -> {
                primary.text = context.getString(R.string.pug_game_play)
                primary.setOnClickListener { kind.open(context, ref) }
            }
            else -> {
                primary.text = context.getString(R.string.pug_game_open)
                primary.setOnClickListener { kind.open(context, ref) }
            }
        }
    }
}
