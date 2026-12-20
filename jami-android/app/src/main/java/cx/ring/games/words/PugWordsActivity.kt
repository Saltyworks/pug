/*
 *  Pug Words: the game screen.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.words

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.games.GameStore
import cx.ring.games.PugGames
import net.jami.games.GameSession
import net.jami.games.GameWire
import net.jami.games.words.PlayCheck
import net.jami.games.words.Tile
import net.jami.games.words.WordGame

class PugWordsActivity : AppCompatActivity() {
    private lateinit var table: PugWordsTableView
    private lateinit var scoreMe: TextView
    private lateinit var scoreThem: TextView
    private lateinit var turnLine: TextView
    private lateinit var status: TextView
    private lateinit var playButton: MaterialButton
    private lateinit var recallButton: MaterialButton
    private lateinit var swapButton: MaterialButton
    private lateinit var passButton: MaterialButton
    private lateinit var buttons: LinearLayout
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var bannerYes: MaterialButton
    private lateinit var bannerNo: MaterialButton
    private var match: PugWordsMatch? = null
    private var closer: AutoCloseable? = null
    private var shownPly = -1
    private var boundTurn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.background))
        }
        // Header: title and scores
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
        }
        header.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            setIconResource(R.drawable.baseline_arrow_back_24)
            contentDescription = getString(R.string.pugwords_back)
            setOnClickListener { finish() }
        })
        header.addView(TextView(this).apply {
            text = getString(R.string.pugwords_name)
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            setIconResource(R.drawable.baseline_more_vert_24)
            contentDescription = getString(R.string.pugwords_more)
            setOnClickListener { showMoreMenu() }
        })
        root.addView(header)

        val scores = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), (4 * dp).toInt())
        }
        scoreMe = scoreChip(true)
        scoreThem = scoreChip(false)
        scores.addView(scoreMe, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (8 * dp).toInt() })
        scores.addView(scoreThem, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(scores)
        turnLine = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, (2 * dp).toInt(), 0, (6 * dp).toInt())
        }
        root.addView(turnLine)

        banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt())
            setBackgroundResource(R.drawable.pugwords_chip)
            visibility = View.GONE
        }
        bannerText = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.text_primary))
            textSize = 15f
        }
        banner.addView(bannerText)
        val bannerButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        bannerNo = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply { isAllCaps = false }
        bannerYes = MaterialButton(this).apply { isAllCaps = false }
        bannerButtons.addView(bannerNo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (8 * dp).toInt() })
        bannerButtons.addView(bannerYes)
        banner.addView(bannerButtons)
        root.addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins((16 * dp).toInt(), 0, (16 * dp).toInt(), (8 * dp).toInt())
        })

        table = PugWordsTableView(this)
        root.addView(table, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        status = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(getColor(R.color.text_primary))
            setPadding((16 * dp).toInt(), (6 * dp).toInt(), (16 * dp).toInt(), (6 * dp).toInt())
        }
        root.addView(status)

        buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), (12 * dp).toInt())
        }
        fun outlined(text: Int) = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(text); isAllCaps = false
        }
        recallButton = outlined(R.string.pugwords_shuffle).apply {
            setOnClickListener { if (table.placements().isEmpty()) table.shuffleRack() else table.recall() }
        }
        swapButton = outlined(R.string.pugwords_swap).apply { setOnClickListener { showSwap() } }
        passButton = outlined(R.string.pugwords_pass).apply { setOnClickListener { confirmPass() } }
        playButton = MaterialButton(this).apply {
            setText(R.string.pugwords_play); isAllCaps = false
            setOnClickListener { play() }
        }
        val lp = { LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (6 * dp).toInt() } }
        buttons.addView(recallButton, lp())
        buttons.addView(swapButton, lp())
        buttons.addView(passButton, lp())
        buttons.addView(playButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
        root.addView(buttons)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)

        table.onPlacementsChanged = { updateStatus() }
        table.onPickBlankLetter = { done -> pickBlank(done) }

        val account = intent.getStringExtra(EXTRA_ACCOUNT)
        val conv = intent.getStringExtra(EXTRA_CONVERSATION)
        val gameId = intent.getStringExtra(EXTRA_GAME)
        if (account == null || conv == null || gameId == null) { finish(); return }
        val m = PugWordsMatch(this, GameStore.GameRef(account, conv, gameId))
        match = m
        closer = m.observe { refresh() }
        refresh()
        // The first replay reads the word list, so it runs off the main thread.
        Thread { m.reload(); runOnUiThread { if (!isDestroyed) refresh() } }.start()
    }

    override fun onDestroy() {
        closer?.close()
        super.onDestroy()
    }

    private fun showBanner(m: PugWordsMatch) {
        val s = m.session
        when {
            s == null -> banner.visibility = View.GONE
            s.waitingForMyAnswer -> {
                banner.visibility = View.VISIBLE
                bannerText.text = getString(R.string.pugwords_invite_question, m.opponentName, WordsKind.languageLabel(this, s.inviteArg))
                bannerYes.text = getString(R.string.pug_game_accept)
                bannerNo.text = getString(R.string.pug_game_decline)
                bannerYes.visibility = View.VISIBLE
                bannerYes.setOnClickListener { PugGames.accept(this, m.ref) }
                bannerNo.setOnClickListener { PugGames.decline(this, m.ref) }
            }
            s.status == GameSession.Status.INVITED && s.inviterIsMe -> {
                banner.visibility = View.VISIBLE
                bannerText.text = getString(R.string.pug_game_status_waiting_accept)
                bannerYes.visibility = View.GONE
                bannerNo.text = getString(R.string.pug_game_cancel_invite)
                bannerNo.setOnClickListener { PugGames.cancel(this, m.ref) }
            }
            s.isOver -> {
                banner.visibility = View.VISIBLE
                bannerText.text = m.endText(this)
                bannerYes.visibility = View.VISIBLE
                bannerYes.text = getString(R.string.pugwords_rematch)
                bannerYes.setOnClickListener { rematch(s) }
                bannerNo.text = getString(R.string.pugwords_close)
                bannerNo.setOnClickListener { finish() }
            }
            else -> banner.visibility = View.GONE
        }
    }

    private fun rematch(s: GameSession) {
        val m = match ?: return
        val language = net.jami.games.words.WordsEngine.languageOf(s.inviteArg) ?: return
        val next = GameStore.GameRef(m.ref.accountId, m.ref.conversationUri, GameWire.newId())
        PugGames.send(this, next, WordsKind, GameWire.INVITE, 0, net.jami.games.words.WordsEngine.inviteArg(language),
            getString(R.string.pug_game_msg_invite, getString(R.string.pugwords_name)))
        WordsKind.open(this, next)
        finish()
    }

    private fun scoreChip(me: Boolean) = TextView(this).apply {
        val dp = resources.displayMetrics.density
        gravity = Gravity.CENTER
        textSize = 15f
        setTypeface(typeface, Typeface.BOLD)
        setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
        setBackgroundResource(R.drawable.pugwords_chip)
        setTextColor(getColor(R.color.text_primary))
        tag = me
    }

    private fun refresh() {
        val m = match ?: return
        showBanner(m)
        // The game buttons only make sense while the game is going on.
        buttons.visibility = if (m.session?.status == GameSession.Status.ACTIVE) View.VISIBLE else View.GONE
        val g = m.game ?: run {
            val s = m.session
            status.text = if (s == null) getString(R.string.pugwords_loading) else PugGames.statusText(this, s)
            turnLine.text = s?.let { WordsKind.languageLabel(this, it.inviteArg) } ?: ""
            scoreMe.text = getString(R.string.pugwords_you)
            scoreThem.text = m.opponentName
            setButtons(false, null)
            return
        }
        if (g.ply != shownPly || table.game == null || boundTurn != m.myTurn) {
            // Keep tiles the player is arranging if only the game object was rebuilt.
            table.bind(g, m.mySeat, m.myTurn, popLastMove = g.ply != shownPly)
            shownPly = g.ply
            boundTurn = m.myTurn
        } else table.rebind(g)
        scoreMe.text = getString(R.string.pugwords_score_line, getString(R.string.pugwords_you), g.scores[m.mySeat])
        scoreThem.text = getString(R.string.pugwords_score_line, m.opponentName, g.scores[1 - m.mySeat])
        val active = m.myTurn
        scoreMe.isActivated = active
        scoreThem.isActivated = !active && m.session?.status == GameSession.Status.ACTIVE
        turnLine.text = when {
            m.session?.isOver == true -> m.endText(this)
            m.myTurn -> getString(R.string.pugwords_your_turn_bag, g.bagSize)
            else -> getString(R.string.pugwords_their_turn_bag, m.opponentName, g.bagSize)
        }
        updateStatus()
    }

    private fun setButtons(myTurn: Boolean, check: PlayCheck?) {
        val g = match?.game
        playButton.isEnabled = myTurn && check?.ok == true
        swapButton.isEnabled = myTurn && g != null && g.bagSize >= WordGame.RACK
        passButton.isEnabled = myTurn
        recallButton.setText(if (table.placements().isEmpty()) R.string.pugwords_shuffle else R.string.pugwords_recall)
    }

    private fun updateStatus() {
        val m = match ?: return
        val g = m.game ?: return
        val placements = table.placements()
        if (m.session?.isOver == true || !m.myTurn) {
            setButtons(false, null)
            val last = g.history.lastOrNull()
            status.text = last?.let { describe(it, g) } ?: ""
            return
        }
        if (placements.isEmpty()) {
            setButtons(true, null)
            status.text = g.history.lastOrNull()?.let { describe(it, g) } ?: getString(R.string.pugwords_hint_start)
            return
        }
        val check = g.check(placements, m.mySeat)
        setButtons(true, check)
        status.text = when (check.error) {
            null -> getString(R.string.pugwords_will_score, check.words.joinToString(", ") { it.uppercase() }, check.score)
            PlayCheck.Error.UNKNOWN_WORD -> getString(R.string.pugwords_not_word, check.badWords.joinToString(", ") { it.uppercase() })
            PlayCheck.Error.NOT_IN_LINE -> getString(R.string.pugwords_err_line)
            PlayCheck.Error.GAP -> getString(R.string.pugwords_err_gap)
            PlayCheck.Error.NOT_CONNECTED -> getString(R.string.pugwords_err_connect)
            PlayCheck.Error.MISSES_START -> getString(R.string.pugwords_err_start)
            PlayCheck.Error.TOO_SHORT -> getString(R.string.pugwords_err_short)
            else -> ""
        }
        playButton.text = if (check.ok) getString(R.string.pugwords_play_points, check.score) else getString(R.string.pugwords_play)
    }

    private fun describe(p: WordGame.Played, g: WordGame): String {
        val m = match ?: return ""
        val who = if (p.seat == m.mySeat) getString(R.string.pugwords_you) else m.opponentName
        return when (p.kind) {
            'w' -> getString(R.string.pugwords_last_play, who, p.words.firstOrNull()?.uppercase() ?: "", p.score)
            'x' -> getString(R.string.pugwords_last_swap, who)
            else -> getString(R.string.pugwords_last_pass, who)
        }
    }

    private fun play() {
        val m = match ?: return
        val g = m.game ?: return
        val placements = table.placements()
        if (!g.check(placements, m.mySeat).ok) return
        m.send(WordGame.playText(placements))
    }

    private fun confirmPass() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pugwords_pass_title)
            .setMessage(R.string.pugwords_pass_message)
            .setPositiveButton(R.string.pugwords_pass) { _, _ -> table.recall(); match?.send(WordGame.PASS) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showSwap() {
        val m = match ?: return
        val g = m.game ?: return
        table.recall()
        val tiles: List<Tile> = table.rackTiles()
        val labels = tiles.map { if (it.blank) getString(R.string.pugwords_blank) else g.language.letter(it.letter).uppercaseChar().toString() }.toTypedArray()
        val checked = BooleanArray(tiles.size)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pugwords_swap_title)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(R.string.pugwords_swap) { _, _ ->
                val chosen = tiles.filterIndexed { i, _ -> checked[i] }
                if (chosen.isNotEmpty()) m.send(WordGame.swapText(chosen))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pickBlank(done: (Int) -> Unit) {
        val g = match?.game ?: return done(-1)
        val dp = resources.displayMetrics.density
        val grid = GridLayout(this).apply { columnCount = 6; setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), 0) }
        var picked = -1
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pugwords_blank_title)
            .setView(ScrollView(this).apply { addView(grid) })
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { done(picked) }
            .create()
        for (i in 0 until g.language.size) {
            grid.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = g.language.letter(i).uppercaseChar().toString()
                minWidth = 0; minimumWidth = 0
                insetTop = 0; insetBottom = 0
                setPadding(0, 0, 0, 0)
                setOnClickListener { picked = i; dialog.dismiss() }
            }, GridLayout.LayoutParams().apply { width = (44 * dp).toInt(); height = (44 * dp).toInt(); setMargins((2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt()) })
        }
        dialog.show()
    }

    private fun showMoreMenu() {
        val m = match ?: return
        val items = arrayOf(getString(R.string.pugwords_moves), getString(R.string.pugwords_rules), getString(R.string.pugwords_resign), getString(R.string.pugwords_licences))
        MaterialAlertDialogBuilder(this).setItems(items) { _, which ->
            when (which) {
                0 -> showMoves()
                1 -> showRules()
                3 -> MaterialAlertDialogBuilder(this).setTitle(R.string.pugwords_licences)
                    .setMessage(R.string.pugwords_licences_text).setPositiveButton(android.R.string.ok, null).show()
                2 -> if (m.session?.status == GameSession.Status.ACTIVE) MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.pugwords_resign_title)
                    .setPositiveButton(R.string.pugwords_resign) { _, _ -> m.resign() }
                    .setNegativeButton(android.R.string.cancel, null).show()
            }
        }.show()
    }

    private fun showMoves() {
        val g = match?.game ?: return
        val text = if (g.history.isEmpty()) getString(R.string.pugwords_no_moves)
            else g.history.mapIndexed { i, p -> "${i + 1}. " + describe(p, g) }.joinToString("\n")
        MaterialAlertDialogBuilder(this).setTitle(R.string.pugwords_moves).setMessage(text).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun showRules() {
        MaterialAlertDialogBuilder(this).setTitle(R.string.pugwords_rules)
            .setMessage(getString(R.string.pugwords_rules_text, WordGame.BINGO))
            .setPositiveButton(android.R.string.ok, null).show()
    }

    companion object {
        const val EXTRA_ACCOUNT = "accountId"
        const val EXTRA_CONVERSATION = "conversationId"
        const val EXTRA_GAME = "gameId"

        fun intent(context: Context, accountId: String, conversationId: String, gameId: String) =
            Intent(context, PugWordsActivity::class.java)
                .putExtra(EXTRA_ACCOUNT, accountId)
                .putExtra(EXTRA_CONVERSATION, conversationId)
                .putExtra(EXTRA_GAME, gameId)
    }
}
