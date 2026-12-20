/*
 *  Pug games: the list of games.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import cx.ring.R
import cx.ring.application.JamiApplication
import cx.ring.utils.PugAccent
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import net.jami.games.GameSession
import java.util.concurrent.TimeUnit

/** Every game on this phone, with the ones waiting for you first. */
class GamesActivity : AppCompatActivity() {
    private val disposables = CompositeDisposable()
    private val names = HashMap<String, String>()
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        buildUi()
        disposables.add(GameStore.updates
            .throttleLatest(300, TimeUnit.MILLISECONDS)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({ refresh() }) {})
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        disposables.dispose()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.background))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(16), dp(4))
        }
        bar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.baseline_arrow_back_24)
            imageTintList = ColorStateList.valueOf(color(R.color.text_primary))
            contentDescription = getString(R.string.pug_game_back)
            val attrs = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
            background = attrs.getDrawable(0)
            attrs.recycle()
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        bar.addView(TextView(this).apply {
            text = getString(R.string.pug_games_title)
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_primary))
            setPadding(dp(8), 0, 0, 0)
        })
        root.addView(bar)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private class Item(val ref: GameStore.GameRef, val kind: GameKind, val session: GameSession)

    private fun refresh() {
        val app = JamiApplication.instance
        val accounts = app?.mAccountService?.observableAccountList?.blockingFirst().orEmpty()
        val items = accounts.flatMap { a -> GameStore.games(a.accountId) }.mapNotNull { ref ->
            val kind = PugGames.kind(GameStore.kindOf(ref)) ?: return@mapNotNull null
            val s = PugGames.session(ref) ?: return@mapNotNull null
            Item(ref, kind, s)
        }.filter { it.session.status != GameSession.Status.CANCELLED && it.session.status != GameSession.Status.DECLINED }
        val yourTurn = items.filter { it.session.isMyTurn || it.session.waitingForMyAnswer || it.session.drawOfferedByMe == false }
        val waiting = items.filter { !it.session.isOver && it !in yourTurn }
        val finished = items.filter { it.session.isOver }.sortedByDescending { it.session.lastActivity }.take(30)

        list.removeAllViews()
        if (items.isEmpty()) {
            list.addView(TextView(this).apply {
                text = getString(R.string.pug_games_empty)
                textSize = 15f
                setTextColor(color(R.color.text_secondary))
                setPadding(dp(4), dp(24), dp(4), 0)
            })
            return
        }
        section(R.string.pug_games_your_turn, yourTurn.sortedByDescending { it.session.lastActivity })
        section(R.string.pug_games_their_turn, waiting.sortedByDescending { it.session.lastActivity })
        section(R.string.pug_games_finished, finished)
    }

    private fun section(title: Int, items: List<Item>) {
        if (items.isEmpty()) return
        list.addView(TextView(this).apply {
            text = getString(title)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(PugAccent.color(context, R.attr.pugAccent))
            setPadding(dp(4), dp(16), dp(4), dp(6))
        })
        for (item in items) list.addView(row(item))
    }

    private fun row(item: Item): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = ContextCompat.getDrawable(context, R.drawable.pug_game_banner_bg)
            setOnClickListener { item.kind.open(this@GamesActivity, item.ref) }
        }
        val preview = item.kind.createPreview(this)
        item.kind.bindPreview(preview, item.session)
        row.addView(FrameLayout(this).apply { addView(preview) }, LinearLayout.LayoutParams(dp(64), dp(64)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        val title = TextView(this).apply {
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.text_primary))
            maxLines = 1
        }
        val key = item.ref.accountId + "|" + item.ref.conversationUri
        fun setTitle() {
            val game = getString(item.kind.nameRes)
            title.text = names[key]?.let { getString(R.string.pug_games_row_title, game, it) } ?: game
        }
        setTitle()
        if (names[key] == null) PugGames.conversation(item.ref)?.let { c ->
            JamiApplication.instance?.mContactService?.getLoadedConversation(c)?.let { single ->
                disposables.add(single.observeOn(AndroidSchedulers.mainThread()).subscribe({ vm ->
                    names[key] = vm.title
                    setTitle()
                }) {})
            }
        }
        texts.addView(title)
        texts.addView(TextView(this).apply {
            text = PugGames.statusText(context, item.session)
            textSize = 14f
            setTextColor(if (item.session.isMyTurn || item.session.waitingForMyAnswer) PugAccent.color(context, R.attr.pugAccent) else color(R.color.text_secondary))
        })
        item.kind.detailText(this, item.session)?.let { d ->
            texts.addView(TextView(this).apply { text = d; textSize = 13f; setTextColor(color(R.color.text_secondary)) })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row.also {
            it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        }
    }
}
