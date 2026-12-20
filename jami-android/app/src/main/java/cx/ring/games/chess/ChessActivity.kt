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
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.format.DateUtils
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
import androidx.core.content.res.ResourcesCompat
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
    private var userFlipped = false

    private lateinit var board: ChessBoardView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var opponentCard: PlayerCard
    private lateinit var myCard: PlayerCard
    private lateinit var chips: LinearLayout
    private lateinit var chipsScroll: HorizontalScrollView
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var bannerYes: MaterialButton
    private lateinit var bannerNo: MaterialButton
    private lateinit var drawButton: LinearLayout
    private lateinit var resignButton: LinearLayout
    private lateinit var rematchButton: LinearLayout
    private var accent = 0
    private var onAccent = 0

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

    private fun rounded(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }

    /** A player's card: initial in a circle, name, details, captured pieces and a turn pill. */
    private inner class PlayerCard {
        val root = LinearLayout(this@ChessActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val avatar = TextView(this@ChessActivity).apply {
            gravity = Gravity.CENTER
            textSize = 17f
            typeface = ResourcesCompat.getFont(context, R.font.manrope_extrabold)
        }
        val name = TextView(this@ChessActivity).apply {
            textSize = 15f
            typeface = ResourcesCompat.getFont(context, R.font.manrope_extrabold)
            setTextColor(color(R.color.text_primary))
            maxLines = 1
        }
        val detail = TextView(this@ChessActivity).apply {
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            maxLines = 1
        }
        val captured = LinearLayout(this@ChessActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val pill = TextView(this@ChessActivity).apply {
            textSize = 12f
            typeface = ResourcesCompat.getFont(context, R.font.manrope_extrabold)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }

        init {
            root.addView(avatar, LinearLayout.LayoutParams(dp(40), dp(40)))
            val texts = LinearLayout(this@ChessActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
            texts.addView(name)
            texts.addView(detail)
            root.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            root.addView(captured)
            root.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }

        fun bind(label: String, initialColor: Int, onInitial: Int, details: String, turn: Boolean, pillText: String?) {
            name.text = label
            avatar.text = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            avatar.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(initialColor) }
            avatar.setTextColor(onInitial)
            detail.text = details
            root.background = rounded(color(R.color.surface_container), 18).apply {
                if (turn) setStroke(dp(2), accent)
            }
            pill.isVisible = pillText != null
            pill.text = pillText
            pill.background = rounded(accent, 14)
            pill.setTextColor(onAccent)
        }
    }

    private fun actionButton(icon: Int, label: Int, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(0, dp(12), 0, dp(10))
        background = rounded(color(R.color.surface_container), 18)
        foreground = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).let { a -> a.getDrawable(0).also { a.recycle() } }
        isClickable = true
        setOnClickListener { onClick() }
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(color(R.color.text_primary))
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        addView(TextView(context).apply {
            text = getString(label)
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(4), 0, 0)
            gravity = Gravity.CENTER_HORIZONTAL
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun buildUi() {
        accent = PugAccent.color(this, R.attr.pugAccent)
        onAccent = PugAccent.color(this, R.attr.pugOnAccent)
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
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), 0, 0, 0) }
        title = TextView(this).apply {
            textSize = 19f
            typeface = ResourcesCompat.getFont(context, R.font.manrope_extrabold)
            setTextColor(color(R.color.text_primary))
            maxLines = 1
        }
        subtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
            maxLines = 1
        }
        titles.addView(title)
        titles.addView(subtitle)
        bar.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconButton(R.drawable.baseline_forum_24, R.string.pug_game_open_chat) { openChat() },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(bar)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(12))
        }
        val cardLp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(16); marginEnd = dp(16); topMargin = dp(6); bottomMargin = dp(6) } }

        opponentCard = PlayerCard()
        body.addView(opponentCard.root, cardLp())

        board = ChessBoardView(this).apply {
            listener = this@ChessActivity
            contentDescription = getString(R.string.pug_chess_board)
            elevation = dp(10).toFloat()
        }
        body.addView(FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(4), 0, dp(10))
            addView(board, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(12); marginEnd = dp(12) })

        myCard = PlayerCard()
        body.addView(myCard.root, cardLp())

        // Invite and draw-offer questions.
        banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            background = rounded(color(R.color.surface_container_high), 18)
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
        body.addView(banner, cardLp())

        // Moves as chips; the latest is highlighted.
        chipsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(16), 0, dp(16), 0)
            // Moves that scroll out of view fade at the edges instead of being cut off.
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(28))
        }
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        chipsScroll.addView(chips)
        body.addView(chipsScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(6), dp(12), dp(12))
        }
        drawButton = actionButton(R.drawable.pug_game_draw_24, R.string.pug_game_offer_draw) { offerDraw() }
        resignButton = actionButton(R.drawable.pug_game_flag_24, R.string.pug_game_resign) { confirmResign() }
        rematchButton = actionButton(R.drawable.baseline_refresh_24, R.string.pug_game_rematch) { rematch() }
        val flipButton = actionButton(R.drawable.pug_game_flip_24, R.string.pug_game_flip) {
            userFlipped = !userFlipped
            refresh()
        }
        val lp = { LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) } }
        actions.addView(drawButton, lp())
        actions.addView(resignButton, lp())
        actions.addView(rematchButton, lp())
        actions.addView(flipButton, lp())
        root.addView(actions)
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

    /** When the opponent last moved, as "2 hours ago". */
    private fun lastMoveAgo(s: GameSession): String? {
        val last = GameStore.events(ref).filter { !it.fromMe && it.type == GameWire.MOVE }.maxOfOrNull { it.timestamp } ?: return null
        return DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    }

    private fun refresh() {
        val s = PugGames.session(ref)
        session = s
        if (s == null) {
            title.text = getString(R.string.pug_chess_name)
            subtitle.text = getString(R.string.pug_game_loading)
            board.interactive = false
            return
        }
        val game = (s.engineOrNull as? ChessEngine)?.game ?: Chess.Game()
        title.text = if (opponentName.isNotEmpty()) getString(R.string.pug_chess_title_with, opponentName) else getString(R.string.pug_chess_name)
        val days = ((System.currentTimeMillis() - s.startedAt) / DateUtils.DAY_IN_MILLIS).toInt() + 1
        subtitle.text = if (s.status == GameSession.Status.ACTIVE)
            getString(R.string.pug_chess_subtitle, days, game.ply / 2 + 1) + " · " + PugGames.statusText(this, s)
        else PugGames.statusText(this, s)
        val iAmWhite = ChessKind.iAmWhite(s)
        board.flipped = !iAmWhite xor userFlipped
        if (game.ply != shownPly) {
            val animate = shownPly >= 0 && game.ply == shownPly + 1
            board.setPosition(game.position, game.moves.lastOrNull(), if (animate) game.positionAt(game.ply - 1) else null)
            shownPly = game.ply
        }
        board.interactive = s.isMyTurn

        val active = s.status == GameSession.Status.ACTIVE
        val theirColour = getString(if (iAmWhite) R.string.pug_chess_black else R.string.pug_chess_white)
        val myColour = getString(if (iAmWhite) R.string.pug_chess_white else R.string.pug_chess_black)
        val theirTurn = active && !s.isMyTurn
        val ago = lastMoveAgo(s)
        opponentCard.bind(opponentName.ifEmpty { getString(R.string.pug_game_opponent) }, 0xFF5B6CF0.toInt(), 0xFFFFFFFF.toInt(),
            if (ago != null) getString(R.string.pug_game_moved_ago, theirColour, ago) else theirColour,
            theirTurn, if (theirTurn) getString(R.string.pug_game_status_their_turn) else null)
        myCard.bind(getString(R.string.pug_game_you), accent, onAccent, myColour,
            s.isMyTurn, if (s.isMyTurn) getString(R.string.pug_game_status_your_turn) else null)
        showCaptured(game, iAmWhite)
        showMoves(game)

        drawButton.isVisible = active
        drawButton.isEnabled = s.drawOfferedByMe == null
        drawButton.alpha = if (s.drawOfferedByMe == null) 1f else 0.5f
        resignButton.isVisible = active
        rematchButton.isVisible = s.isOver
        showBanner(s)
    }

    private fun showMoves(game: Chess.Game) {
        chips.removeAllViews()
        if (game.sans.isEmpty()) {
            chips.addView(TextView(this).apply {
                text = getString(R.string.pug_chess_no_moves)
                textSize = 13f
                setTextColor(color(R.color.text_secondary))
            })
            return
        }
        game.sans.forEachIndexed { i, san ->
            if (i % 2 == 0) chips.addView(TextView(this).apply {
                text = "${i / 2 + 1}."
                textSize = 12f
                setTextColor(color(R.color.text_secondary))
                setPadding(if (i == 0) 0 else dp(6), 0, dp(4), 0)
            })
            val latest = i == game.sans.size - 1
            chips.addView(TextView(this).apply {
                text = san
                textSize = 13f
                typeface = ResourcesCompat.getFont(context, if (latest) R.font.manrope_extrabold else R.font.manrope_semibold)
                setTextColor(if (latest) onAccent else color(R.color.text_primary))
                background = rounded(if (latest) accent else color(R.color.surface_container_high), 12)
                setPadding(dp(10), dp(5), dp(10), dp(5))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
        }
        chipsScroll.post { chipsScroll.fullScroll(View.FOCUS_RIGHT) }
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
        fill(myCard.captured, missing(!iAmWhite))
        fill(opponentCard.captured, missing(iAmWhite))
    }

    private fun fill(row: LinearLayout, pieces: List<Char>) {
        row.removeAllViews()
        for (p in pieces.take(10)) {
            row.addView(ImageView(this).apply { setImageResource(ChessPieces.drawable(p)) },
                LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = -dp(4) })
        }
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
