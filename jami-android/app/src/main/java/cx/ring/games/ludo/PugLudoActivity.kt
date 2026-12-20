/*
 *  Ne ljuti se čovječe: the game screen.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.ludo

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.application.JamiApplication
import cx.ring.games.GameStore
import cx.ring.games.PugGames
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import net.jami.games.GameSession
import net.jami.games.ludo.LudoBoard
import net.jami.games.ludo.LudoEngine
import net.jami.games.ludo.LudoGame

class PugLudoActivity : AppCompatActivity() {
    private lateinit var ref: GameStore.GameRef
    private val disposables = CompositeDisposable()
    private var session: GameSession? = null
    /** Display names by Jami id. */
    private val names = HashMap<String, String>()

    private lateinit var board: PugLudoBoardView
    private lateinit var die: PugLudoDieView
    private lateinit var status: TextView
    private lateinit var playersRow: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var primary: MaterialButton
    private lateinit var secondary: MaterialButton

    /** How much of the game's log the board shows. */
    private var shownSteps = -1
    /** The ply whose roll has been shown on the die. */
    private var rolledAtPly = -1
    private var busy = false
    private var skipFirstRoll = false

    private val prefs by lazy { getSharedPreferences("pug_ludo_seen", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val account = intent.getStringExtra(EXTRA_ACCOUNT)
        val conv = intent.getStringExtra(EXTRA_CONVERSATION)
        val game = intent.getStringExtra(EXTRA_GAME)
        if (account == null || conv == null || game == null) { finish(); return }
        ref = GameStore.GameRef(account, conv, game)
        buildUi()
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

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.background))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(8), px(8), px(8), px(4))
        }
        header.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            setIconResource(R.drawable.baseline_arrow_back_24)
            contentDescription = getString(R.string.pugludo_back)
            setOnClickListener { finish() }
        })
        header.addView(TextView(this).apply {
            text = getString(R.string.pugludo_name)
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            setIconResource(R.drawable.baseline_more_vert_24)
            contentDescription = getString(R.string.pugludo_more)
            setOnClickListener { showMoreMenu() }
        })
        root.addView(header)

        playersRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(12), 0, px(12), px(8))
        }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(playersRow)
        })

        board = PugLudoBoardView(this)
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(px(10), 0, px(10), 0)
            addView(board, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(16), px(8), px(16), px(4))
        }
        status = TextView(this).apply {
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
        }
        bottom.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        die = PugLudoDieView(this).apply {
            contentDescription = getString(R.string.pugludo_roll)
            setOnClickListener { rollDie() }
        }
        bottom.addView(die, LinearLayout.LayoutParams(px(84), px(84)))
        root.addView(bottom)

        actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(16), 0, px(16), px(12))
        }
        secondary = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply { isAllCaps = false }
        primary = MaterialButton(this).apply { isAllCaps = false }
        actions.addView(secondary, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = px(8) })
        actions.addView(primary, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(actions)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        board.onPieceTapped = { piece -> play(piece) }
    }

    private fun nameOf(s: GameSession, seat: Int): String {
        val p = s.players.getOrNull(seat) ?: return "?"
        if (p.isMe) return getString(R.string.pugludo_you)
        names[p.uri]?.let { return it }
        names[p.uri] = p.uri.take(8)
        val app = JamiApplication.instance
        if (app != null && p.uri.length > 8) disposables.add(app.mContactService.getLoadedContact(ref.accountId, p.uri)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ vm -> names[p.uri] = vm.displayName; if (!busy) refresh() }) {})
        return names[p.uri]!!
    }

    private fun refresh() {
        val s = PugGames.session(ref)
        session = s
        if (s == null) {
            status.text = getString(R.string.pug_game_loading)
            die.isEnabled = false
            actions.isVisible = false
            return
        }
        val game = (s.engineOrNull as? LudoEngine)?.game
        renderPlayers(s, game)
        renderActions(s)
        if (game == null) {
            board.showEmpty(LudoEngine.seats(s.inviteArg))
            status.text = PugGames.statusText(this, s)
            die.isEnabled = false
            die.setFace(0)
            // No dice before the game starts.
            die.isVisible = false
            return
        }
        die.isVisible = true
        if (busy) return
        val seen = prefs.getInt(ref.toString(), -1)
        when {
            shownSteps < 0 && seen in 0 until game.log.size -> {
                // Moves arrived while the screen was closed: show the board before them, then play them.
                shownSteps = game.log.size
                PugLudoKind.replayed(s, seen)?.let { board.show(it, s.mySeat) }
                animateSteps(s, game, game.log.subList(seen, game.log.size).toList())
            }
            shownSteps < 0 || shownSteps > game.log.size -> {
                shownSteps = game.log.size
                board.show(game, s.mySeat)
                settle(s, game)
            }
            shownSteps < game.log.size -> {
                val steps = game.log.subList(shownSteps, game.log.size).toList()
                shownSteps = game.log.size
                animateSteps(s, game, steps)
            }
            else -> settle(s, game)
        }
    }

    /** Shows each roll on the die and slides each move, one after the other. */
    private fun animateSteps(s: GameSession, game: LudoGame, steps: List<LudoGame.Step>) {
        busy = true
        die.isEnabled = false
        fun playStep(i: Int) {
            if (isDestroyed) return
            if (i >= steps.size) {
                busy = false
                board.show(game, s.mySeat)
                settle(s, game)
                // Something may have arrived while the pieces were moving.
                refresh()
                return
            }
            val step = steps[i]
            val value = when (step) {
                is LudoGame.Step.Moved -> step.value
                is LudoGame.Step.Wasted -> step.value
                is LudoGame.Step.Resigned -> 0
            }
            val slide = {
                if (step is LudoGame.Step.Moved) board.animateMove(game, step) { playStep(i + 1) } else playStep(i + 1)
            }
            // The roll of a move this phone just played is already on the die.
            if (value == 0 || (i == 0 && skipFirstRoll && step.player == s.mySeat)) {
                skipFirstRoll = false
                slide()
                return
            }
            die.tint = board.colourInt(game.colourOf(step.player))
            status.text = if (step.player == s.mySeat) getString(R.string.pugludo_you_rolled, value)
                else getString(R.string.pugludo_they_rolled, nameOf(s, step.player), value)
            die.roll(value) { die.postDelayed({ slide() }, if (step is LudoGame.Step.Wasted) 450L else 200L) }
        }
        playStep(0)
    }

    /** Shows whose turn it is and what the player can do. */
    private fun settle(s: GameSession, game: LudoGame) {
        prefs.edit().putInt(ref.toString(), game.log.size).apply()
        if (s.status == GameSession.Status.FINISHED || game.finished) {
            die.isEnabled = false
            val winner = s.winnerSeat ?: game.winner
            if (winner >= 0) die.tint = board.colourInt(game.colourOf(winner))
            status.text = when {
                winner == s.mySeat -> getString(R.string.pugludo_you_won)
                winner >= 0 -> getString(R.string.pugludo_they_won, nameOf(s, winner))
                else -> PugGames.statusText(this, s)
            }
            return
        }
        die.tint = board.colourInt(game.colourOf(game.turn))
        if (s.isMyTurn) {
            if (rolledAtPly == game.ply) {
                die.isEnabled = false
                die.setFace(game.roll)
                board.show(game, s.mySeat)
                status.text = getString(if (game.legal.size == 1) R.string.pugludo_tap_piece_one else R.string.pugludo_tap_piece, game.roll)
            } else {
                die.isEnabled = true
                die.setFace(0)
                status.text = getString(R.string.pugludo_your_turn)
            }
        } else {
            die.isEnabled = false
            if (!die.rolling) die.setFace(0)
            status.text = getString(R.string.pugludo_their_turn, nameOf(s, game.turn))
        }
    }

    private fun rollDie() {
        val s = session ?: return
        val game = (s.engineOrNull as? LudoEngine)?.game ?: return
        if (busy || !s.isMyTurn || rolledAtPly == game.ply || die.rolling) return
        die.isEnabled = false
        die.tint = board.colourInt(game.colourOf(s.mySeat))
        die.roll(game.roll) {
            rolledAtPly = game.ply
            session?.let { cur -> (cur.engineOrNull as? LudoEngine)?.game?.let { settle(cur, it) } }
        }
    }

    private fun play(piece: Int) {
        val s = session ?: return
        val game = (s.engineOrNull as? LudoEngine)?.game ?: return
        if (!s.isMyTurn || rolledAtPly != game.ply || piece !in game.legal) return
        skipFirstRoll = true
        PugGames.move(this, ref, s, piece.toString())
    }

    private fun renderActions(s: GameSession) {
        actions.isVisible = true
        secondary.isVisible = true
        primary.isVisible = true
        primary.isEnabled = true
        when {
            s.waitingForMyAnswer -> {
                primary.text = getString(R.string.pugludo_join)
                primary.setOnClickListener { PugGames.accept(this, ref) }
                if (s.playerCount.last == 2) {
                    secondary.text = getString(R.string.pug_game_decline)
                    secondary.setOnClickListener { PugGames.decline(this, ref) }
                } else secondary.isVisible = false
            }
            s.status == GameSession.Status.INVITED && s.inviterIsMe -> {
                secondary.text = getString(R.string.pug_game_cancel_invite)
                secondary.setOnClickListener { PugGames.cancel(this, ref) }
                primary.text = getString(R.string.pugludo_start_now)
                primary.isEnabled = PugLudoKind.canStartEarly(s)
                primary.isVisible = s.playerCount.last > 2
                primary.setOnClickListener { PugGames.startNow(this, ref) }
            }
            s.isOver -> {
                secondary.isVisible = false
                primary.text = getString(R.string.pug_game_rematch)
                primary.setOnClickListener {
                    val next = PugLudoKind.rematch(this, ref, LudoEngine.seats(s.inviteArg))
                    PugLudoKind.open(this, next)
                    finish()
                }
            }
            else -> actions.isVisible = false
        }
    }

    private fun renderPlayers(s: GameSession, game: LudoGame?) {
        playersRow.removeAllViews()
        val seats = game?.players ?: LudoEngine.seats(s.inviteArg)
        val colours = LudoBoard.coloursFor(seats)
        for (p in 0 until seats) {
            val colour = board.colourInt(colours[p])
            val seated = p < s.players.size
            val active = game != null && !game.finished && game.turn == p && s.status == GameSession.Status.ACTIVE
            val chip = TextView(this).apply {
                text = buildString {
                    append(if (seated) nameOf(s, p) else getString(R.string.pugludo_free_seat))
                    if (game != null) append("  ").append(getString(R.string.pugludo_home_count, game.piecesHome(p)))
                    if (p in s.left) append(" · ").append(getString(R.string.pugludo_left))
                }
                textSize = 14f
                setTextColor(getColor(if (seated) R.color.text_primary else R.color.text_secondary))
                setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
                setPadding(px(12), px(6), px(12), px(6))
                background = GradientDrawable().apply {
                    cornerRadius = px(20).toFloat()
                    setColor(ColorUtils.setAlphaComponent(colour, if (active) 110 else 40))
                    setStroke(px(if (active) 2 else 1), colour)
                }
            }
            playersRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = px(8)
            })
        }
    }

    private fun showMoreMenu() {
        val s = session
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(getString(R.string.pugludo_rules) to { showRules() })
        if (s != null && s.status == GameSession.Status.ACTIVE && s.mySeat >= 0 && s.mySeat !in s.left) {
            items.add(getString(R.string.pugludo_resign) to {
                MaterialAlertDialogBuilder(this)
                    .setMessage(if (s.players.size - s.left.size > 2) R.string.pugludo_resign_confirm else R.string.pugludo_resign_confirm_two)
                    .setPositiveButton(R.string.pugludo_resign) { _, _ -> session?.let { PugGames.resign(this, ref, it) } }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            })
        }
        MaterialAlertDialogBuilder(this)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .show()
    }

    private fun showRules() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pugludo_rules)
            .setMessage(R.string.pugludo_rules_text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    companion object {
        const val EXTRA_ACCOUNT = "account"
        const val EXTRA_CONVERSATION = "conversation"
        const val EXTRA_GAME = "game"
    }
}
