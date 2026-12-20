/*
 *  Pug chess: the game screen.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.chess

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.application.JamiApplication
import cx.ring.client.ConversationActivity
import cx.ring.games.GameStore
import cx.ring.games.PugGames
import cx.ring.utils.ConversationPath
import cx.ring.utils.PugAccent
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import net.jami.games.Chess
import net.jami.games.ChessEngine
import net.jami.games.GameSession
import net.jami.games.GameWire

/** One chess game with a contact. Moves travel as chat messages, so a game can last for days. */
class ChessActivity : AppCompatActivity(), ChessBoardView.Listener {
    private lateinit var ref: GameStore.GameRef
    private val disposables = CompositeDisposable()
    private var session: GameSession? = null
    private var shownPly = -1
    private var opponentName: String = ""

    private lateinit var board: ChessBoardView
    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var opponentLabel: TextView
    private lateinit var myLabel: TextView
    private lateinit var opponentCaptured: LinearLayout
    private lateinit var myCaptured: LinearLayout
    private lateinit var moves: TextView
    private lateinit var movesScroll: HorizontalScrollView
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var bannerYes: MaterialButton
    private lateinit var bannerNo: MaterialButton
    private lateinit var drawButton: MaterialButton
    private lateinit var resignButton: MaterialButton
    private lateinit var rematchButton: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val account = intent.getStringExtra(EXTRA_ACCOUNT)
        val conv = intent.getStringExtra(EXTRA_CONVERSATION)
        val game = intent.getStringExtra(EXTRA_GAME)
        if (account == null || conv == null || game == null) { finish(); return }
        ref = GameStore.GameRef(account, conv, game)
        buildUi()
        loadOpponent()
        disposables.add(GameStore.updates
            .filter { it == ref }
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ refresh() }) {})
        // Catch up with any moves already in the chat.
        PugGames.conversation(ref)?.let { c ->
            disposables.add(c.sortedHistory
                .subscribeOn(Schedulers.io())
                .subscribe({ list -> list.forEach { PugGames.ingest(it) } }) {})
        }
        refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        disposables.dispose()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)

    private fun loadOpponent() {
        val c = PugGames.conversation(ref) ?: return
        val app = JamiApplication.instance ?: return
        disposables.add(app.mContactService.getLoadedConversation(c)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ vm -> opponentName = vm.title; refresh() }) {})
    }

    private fun buildUi() {
        val accent = PugAccent.color(this, R.attr.pugAccent)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.background))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        // Top bar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(8), dp(4))
        }
        bar.addView(iconButton(R.drawable.baseline_arrow_back_24, R.string.pug_game_back) { finish() },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
        title = TextView(this).apply {
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_primary))
            maxLines = 1
        }
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(accent)
            maxLines = 1
        }
        titles.addView(title)
        titles.addView(status)
        bar.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconButton(R.drawable.baseline_forum_24, R.string.pug_game_open_chat) { openChat() },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(bar)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(16))
        }

        val (oppRow, oppLabel, oppCap) = playerRow()
        opponentLabel = oppLabel; opponentCaptured = oppCap
        body.addView(oppRow)

        board = ChessBoardView(this).apply {
            listener = this@ChessActivity
            contentDescription = getString(R.string.pug_chess_board)
        }
        body.addView(FrameLayout(this).apply { addView(board, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6); bottomMargin = dp(6) })

        val (meRow, meLabel, meCap) = playerRow()
        myLabel = meLabel; myCaptured = meCap
        body.addView(meRow)

        // Invite and draw-offer questions.
        banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            background = ContextCompat.getDrawable(context, R.drawable.pug_game_banner_bg)
            isVisible = false
        }
        bannerText = TextView(this).apply { textSize = 15f; setTextColor(color(R.color.text_primary)) }
        banner.addView(bannerText)
        val bannerButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        bannerNo = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        bannerYes = MaterialButton(this)
        bannerButtons.addView(bannerNo)
        bannerButtons.addView(bannerYes, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        banner.addView(bannerButtons)
        body.addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        // Moves played so far.
        movesScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        moves = TextView(this).apply {
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(4), dp(12), dp(4), dp(8))
            typeface = Typeface.create(typeface, Typeface.NORMAL)
        }
        movesScroll.addView(moves)
        body.addView(movesScroll)

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        drawButton = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.pug_game_offer_draw)
            setOnClickListener { offerDraw() }
        }
        resignButton = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.pug_game_resign)
            setOnClickListener { confirmResign() }
        }
        rematchButton = MaterialButton(this).apply {
            text = getString(R.string.pug_game_rematch)
            setOnClickListener { rematch() }
        }
        val lp = { LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) } }
        actions.addView(drawButton, lp())
        actions.addView(resignButton, lp())
        actions.addView(rematchButton, lp())
        body.addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun iconButton(icon: Int, desc: Int, onClick: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(color(R.color.text_primary))
        contentDescription = getString(desc)
        val attrs = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
        background = attrs.getDrawable(0)
        attrs.recycle()
        setOnClickListener { onClick() }
    }

    private fun playerRow(): Triple<LinearLayout, TextView, LinearLayout> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        val label = TextView(this).apply {
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_primary))
            maxLines = 1
        }
        val captured = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(captured)
        return Triple(row, label, captured)
    }

    private fun refresh() {
        val s = PugGames.session(ref)
        session = s
        if (s == null) {
            title.text = getString(R.string.pug_chess_name)
            status.text = getString(R.string.pug_game_loading)
            board.interactive = false
            return
        }
        val game = (s.engineOrNull as? ChessEngine)?.game ?: Chess.Game()
        title.text = if (opponentName.isNotEmpty()) getString(R.string.pug_chess_title_with, opponentName) else getString(R.string.pug_chess_name)
        status.text = PugGames.statusText(this, s)
        val iAmWhite = ChessKind.iAmWhite(s)
        board.flipped = !iAmWhite
        if (game.ply != shownPly) {
            val animate = shownPly >= 0 && game.ply == shownPly + 1
            board.setPosition(game.position, game.moves.lastOrNull(), if (animate) game.positionAt(game.ply - 1) else null)
            shownPly = game.ply
        }
        board.interactive = s.isMyTurn
        opponentLabel.text = (opponentName.ifEmpty { getString(R.string.pug_game_opponent) }) + "  " +
            getString(if (iAmWhite) R.string.pug_chess_black else R.string.pug_chess_white)
        myLabel.text = getString(R.string.pug_game_you) + "  " + getString(if (iAmWhite) R.string.pug_chess_white else R.string.pug_chess_black)
        showCaptured(game, iAmWhite)
        moves.text = moveListText(game)
        movesScroll.post { movesScroll.fullScroll(View.FOCUS_RIGHT) }

        val active = s.status == GameSession.Status.ACTIVE
        drawButton.isVisible = active
        drawButton.isEnabled = s.drawOfferedByMe == null
        drawButton.text = getString(if (s.drawOfferedByMe == true) R.string.pug_game_draw_offered_by_me else R.string.pug_game_offer_draw)
        resignButton.isVisible = active
        rematchButton.isVisible = s.isOver
        showBanner(s)
    }

    private fun showBanner(s: GameSession) {
        when {
            s.waitingForMyAnswer -> {
                banner.isVisible = true
                bannerText.text = getString(R.string.pug_chess_invite_question,
                    getString(if (ChessKind.iAmWhite(s)) R.string.pug_chess_white else R.string.pug_chess_black))
                bannerYes.text = getString(R.string.pug_game_accept)
                bannerNo.text = getString(R.string.pug_game_decline)
                bannerYes.setOnClickListener { PugGames.accept(this, ref) }
                bannerNo.setOnClickListener { PugGames.decline(this, ref) }
                bannerNo.isVisible = true
            }
            s.status == GameSession.Status.INVITED && s.inviterIsMe -> {
                banner.isVisible = true
                bannerText.text = getString(R.string.pug_game_status_waiting_accept)
                bannerYes.isVisible = false
                bannerNo.isVisible = true
                bannerNo.text = getString(R.string.pug_game_cancel_invite)
                bannerNo.setOnClickListener { PugGames.cancel(this, ref) }
                return
            }
            s.status == GameSession.Status.ACTIVE && s.drawOfferedByMe == false -> {
                banner.isVisible = true
                bannerText.text = getString(R.string.pug_game_draw_question)
                bannerYes.text = getString(R.string.pug_game_accept)
                bannerNo.text = getString(R.string.pug_game_decline)
                bannerYes.setOnClickListener { session?.let { PugGames.answerDraw(this, ref, it, true) } }
                bannerNo.setOnClickListener { session?.let { PugGames.answerDraw(this, ref, it, false) } }
                bannerNo.isVisible = true
            }
            else -> banner.isVisible = false
        }
        bannerYes.isVisible = true
    }

    private fun showCaptured(game: Chess.Game, iAmWhite: Boolean) {
        // Pieces missing from the board, by the side that took them.
        val start = "PPPPPPPPNNBBRRQ"
        val onBoard = game.position.board.filter { it != Chess.EMPTY }
        fun missing(white: Boolean): List<Char> {
            val counts = HashMap<Char, Int>()
            for (p in start) { val c = if (white) p else p.lowercaseChar(); counts[c] = (counts[c] ?: 0) + 1 }
            for (p in onBoard) counts[p]?.let { counts[p] = it - 1 }
            return "QRBNP".map { if (white) it else it.lowercaseChar() }.flatMap { c -> List((counts[c] ?: 0).coerceAtLeast(0)) { c } }
        }
        fill(myCaptured, missing(!iAmWhite))
        fill(opponentCaptured, missing(iAmWhite))
    }

    private fun fill(row: LinearLayout, pieces: List<Char>) {
        row.removeAllViews()
        for (p in pieces) {
            val id = when (p) {
                'P' -> R.drawable.pug_chess_wp; 'N' -> R.drawable.pug_chess_wn; 'B' -> R.drawable.pug_chess_wb
                'R' -> R.drawable.pug_chess_wr; 'Q' -> R.drawable.pug_chess_wq
                'p' -> R.drawable.pug_chess_bp; 'n' -> R.drawable.pug_chess_bn; 'b' -> R.drawable.pug_chess_bb
                'r' -> R.drawable.pug_chess_br; else -> R.drawable.pug_chess_bq
            }
            row.addView(ImageView(this).apply { setImageResource(id) }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = -dp(3) })
        }
    }

    private fun moveListText(game: Chess.Game): String {
        if (game.sans.isEmpty()) return getString(R.string.pug_chess_no_moves)
        val sb = StringBuilder()
        game.sans.forEachIndexed { i, san ->
            if (i % 2 == 0) sb.append(i / 2 + 1).append(". ")
            sb.append(san).append(if (i % 2 == 0) " " else "   ")
        }
        return sb.toString().trim()
    }

    override fun onMove(move: Chess.Move) {
        val s = session ?: return
        if (!s.isMyTurn) return
        val pos = (s.engine as ChessEngine).game.position
        if (move.promotion == null && pos.legalMoves().count { it.from == move.from && it.to == move.to } > 1) {
            askPromotion(move)
            return
        }
        play(move)
    }

    private fun askPromotion(move: Chess.Move) {
        val names = arrayOf(getString(R.string.pug_chess_queen), getString(R.string.pug_chess_rook),
            getString(R.string.pug_chess_bishop), getString(R.string.pug_chess_knight))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pug_chess_promote_to)
            .setItems(names) { _, which -> play(move.copy(promotion = "qrbn"[which])) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> refresh() }
            .show()
    }

    private fun play(move: Chess.Move) {
        val s = session ?: return
        val pos = (s.engine as ChessEngine).game.position
        val legal = pos.findLegal(move) ?: return
        board.interactive = false
        PugGames.move(this, ref, s, legal.uci)
    }

    private fun offerDraw() {
        val s = session ?: return
        PugGames.offerDraw(this, ref, s)
    }

    private fun confirmResign() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pug_game_resign_title)
            .setMessage(R.string.pug_game_resign_message)
            .setPositiveButton(R.string.pug_game_resign) { _, _ -> session?.let { PugGames.resign(this, ref, it) } }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun rematch() {
        val s = session ?: return
        // Swap colours for the next game.
        val arg = if (ChessKind.iAmWhite(s)) "b" else "w"
        val next = GameStore.GameRef(ref.accountId, ref.conversationUri, GameWire.newId())
        PugGames.send(this, next, ChessKind, GameWire.INVITE, 0, arg,
            getString(R.string.pug_game_msg_invite, getString(R.string.pug_chess_name)))
        startActivity(ChessKind.intent(this, next))
        finish()
    }

    private fun openChat() {
        val c = PugGames.conversation(ref) ?: return
        startActivity(Intent(Intent.ACTION_VIEW, ConversationPath.toUri(c), this, ConversationActivity::class.java))
    }

    companion object {
        const val EXTRA_ACCOUNT = "account"
        const val EXTRA_CONVERSATION = "conversation"
        const val EXTRA_GAME = "game"
    }
}
