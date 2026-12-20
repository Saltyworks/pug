/*
 *  Pug Words as a chat game.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.words

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.application.JamiApplication
import cx.ring.games.GameKindWithScreen
import cx.ring.games.GameStore
import net.jami.games.GameSession
import net.jami.games.GameSetup
import net.jami.games.TurnEngine
import net.jami.games.words.WordGame
import net.jami.games.words.WordLanguage
import net.jami.games.words.WordsEngine

object WordsKind : GameKindWithScreen {
    override val id = WordsEngine.KIND
    override val nameRes = R.string.pugwords_name
    override val iconRes = R.drawable.pugwords_game_icon

    override fun engineFor(setup: GameSetup): TurnEngine? {
        val context = JamiApplication.instance
        // The other player's phone already checked their words. On the main thread (chat cards),
        // don't wait for the word list: moves replay the same either way.
        val main = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
        return WordsEngine.create(setup) { language ->
            context?.let { if (main) PugWordsDictionaries.getIfLoaded(it, language) else PugWordsDictionaries.get(it, language) }
        }
    }

    override fun acceptArg(): String = WordsEngine.newSeedHalf()

    override fun chooseOptions(activity: Activity, group: Boolean, invite: (String) -> Unit) {
        val first = PugWordsDictionaries.defaultLanguage(activity)
        val languages = listOf(first) + WordLanguage.ALL.filter { it !== first }
        var chosen = 0
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pugwords_pick_language)
            .setSingleChoiceItems(languages.map { PugWordsDictionaries.languageName(activity, it) }.toTypedArray(), 0) { _, which -> chosen = which }
            .setPositiveButton(R.string.pugwords_invite_send) { _, _ -> invite(WordsEngine.inviteArg(languages[chosen])) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun languageLabel(context: Context, inviteArg: String): String =
        WordsEngine.languageOf(inviteArg)?.let { context.getString(R.string.pugwords_word_list, PugWordsDictionaries.languageName(context, it)) } ?: ""

    override fun intent(context: Context, ref: GameStore.GameRef): Intent =
        PugWordsActivity.intent(context, ref.accountId, ref.conversationUri, ref.gameId)

    override fun createPreview(context: Context): View = PugWordsTableView(context).apply { preview = true }

    override fun bindPreview(view: View, session: GameSession) {
        (view as? PugWordsTableView)?.showPreview((session.engineOrNull as? WordsEngine)?.game)
    }

    override fun moveText(context: Context, session: GameSession, arg: String): String {
        val game = (session.engineOrNull as? WordsEngine)?.game
        return when {
            arg == WordGame.PASS -> context.getString(R.string.pugwords_msg_pass)
            arg.startsWith("x") -> context.getString(R.string.pugwords_msg_swap)
            game != null -> {
                val check = WordGame.parsePlacements(arg.substring(1))?.let { game.check(it) }
                context.getString(R.string.pugwords_msg_play, check?.words?.firstOrNull()?.uppercase() ?: "", check?.score ?: 0)
            }
            else -> context.getString(R.string.pugwords_name)
        }
    }

    override fun detailText(context: Context, session: GameSession): String? {
        val game = (session.engineOrNull as? WordsEngine)?.game ?: return languageLabel(context, session.inviteArg)
        val me = session.mySeat.takeIf { it >= 0 } ?: 0
        return context.getString(R.string.pugwords_detail_score, game.scores[me], game.scores[1 - me]) +
            " · " + PugWordsDictionaries.languageName(context, game.language)
    }

    override fun reasonText(context: Context, reason: String): String? = when (reason) {
        WordsEngine.REASON_OUT -> context.getString(R.string.pugwords_reason_out)
        WordsEngine.REASON_SCORELESS -> context.getString(R.string.pugwords_reason_scoreless)
        else -> null
    }
}
