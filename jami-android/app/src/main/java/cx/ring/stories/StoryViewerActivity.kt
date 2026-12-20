/*
 *  Pug stories: watching stories.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.bumptech.glide.Glide
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.application.JamiApplication
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import net.jami.model.Account
import net.jami.model.Uri
import kotlin.math.abs

class StoryViewerActivity : AppCompatActivity() {
    private lateinit var account: Account
    private lateinit var owners: List<String>
    private var ownerIndex = 0
    private var stories: List<Story> = emptyList()
    private var index = 0
    private val disposables = CompositeDisposable()
    private val people = HashMap<String, StoryPerson>()

    private lateinit var content: FrameLayout
    private lateinit var segments: SegmentsView
    private lateinit var avatar: ImageView
    private lateinit var name: TextView
    private lateinit var time: TextView
    private lateinit var captionView: TextView
    private lateinit var ownBar: LinearLayout
    private lateinit var seenBy: TextView
    private lateinit var replyBar: LinearLayout
    private lateinit var replyField: EditText
    private var video: VideoView? = null

    // A plain timer rather than an animator, so that stories keep their pace
    // when the phone's animations are turned off.
    private val handler = Handler(Looper.getMainLooper())
    private var duration = 0L
    private var elapsed = 0L
    private var lastTick = 0L
    private var running = false
    private var paused = false
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.uptimeMillis()
            if (!paused) elapsed += now - lastTick
            lastTick = now
            segments.fraction = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
            if (elapsed >= duration) {
                running = false
                next()
            } else handler.postDelayed(this, 16)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        account = StoryPeople.account(intent.getStringExtra(EXTRA_ACCOUNT) ?: "") ?: run { finish(); return }
        val owner = intent.getStringExtra(EXTRA_OWNER) ?: ""
        owners = intent.getStringArrayListExtra(EXTRA_OWNERS)?.takeIf { owner in it } ?: listOf(owner)
        ownerIndex = owners.indexOf(owner).coerceAtLeast(0)
        buildUi()
        disposables.add(PugStories.store(this, account.accountId).updates
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe { onStoreChanged() })
        if (!openOwner(ownerIndex, fromEnd = false)) finish()
    }

    override fun onPause() {
        super.onPause()
        pause()
    }

    override fun onResume() {
        super.onResume()
        if (!replyField.hasFocus()) resume()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopTimer()
        disposables.dispose()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun load(owner: String): List<Story> {
        val store = PugStories.store(this, account.accountId)
        return if (owner.isEmpty()) store.mine() else store.byOwner()[owner].orEmpty()
    }

    private fun openOwner(i: Int, fromEnd: Boolean): Boolean {
        if (i !in owners.indices) return false
        val list = load(owners[i])
        if (list.isEmpty()) return false
        ownerIndex = i
        stories = list
        index = when {
            fromEnd -> list.size - 1
            owners[i].isEmpty() -> 0
            else -> list.indexOfFirst { !it.seen }.takeIf { it >= 0 } ?: 0
        }
        val owner = owners[i]
        val mine = owner.isEmpty()
        ownBar.visibility = if (mine) View.VISIBLE else View.GONE
        replyBar.visibility = if (mine) View.GONE else View.VISIBLE
        val known = people[owner]
        if (known != null) showPerson(known) else {
            avatar.setImageDrawable(null)
            name.text = ""
            disposables.add(StoryPeople.load(this, account, owner).subscribe({ p ->
                people[owner] = p
                if (owners.getOrNull(ownerIndex) == owner) showPerson(p)
            }) {})
        }
        show()
        return true
    }

    private fun showPerson(p: StoryPerson) {
        avatar.setImageDrawable(p.avatar)
        name.text = if (p.uri.isEmpty()) getString(R.string.story_my_story) else p.name
    }

    private fun onStoreChanged() {
        val current = stories.getOrNull(index) ?: return
        val fresh = load(owners[ownerIndex])
        if (fresh.none { it.id == current.id }) {
            // Deleted or expired while on screen.
            stories = fresh
            if (fresh.isEmpty()) { if (!openOwner(ownerIndex + 1, false)) finish() }
            else { index = index.coerceAtMost(fresh.size - 1); show() }
            return
        }
        stories = fresh
        index = fresh.indexOfFirst { it.id == current.id }
        segments.count = fresh.size
        segments.index = index
        updateSeenBy()
    }

    private fun show() {
        val story = stories.getOrNull(index) ?: return
        stopTimer()
        video?.stopPlayback()
        video = null
        content.removeAllViews()
        segments.count = stories.size
        segments.index = index
        segments.fraction = 0f
        time.text = StoryPeople.timeAgo(this, story.created)
        captionView.text = story.caption
        captionView.visibility = if (story.caption.isBlank()) View.GONE else View.VISIBLE
        content.setBackgroundColor(Color.BLACK)
        val store = PugStories.store(this, account.accountId)
        when (story.kind) {
            StoryKind.TEXT -> {
                content.setBackgroundColor(StoryMedia.background(story.background))
                content.addView(TextView(this).apply {
                    text = story.text
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (story.text.length > 160) 22f else 30f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(28), dp(96), dp(28), dp(140))
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                start(5000L + story.text.length * 30L)
            }
            StoryKind.PHOTO -> {
                val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                content.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                Glide.with(this).load(store.mediaFile(story)).into(image)
                start(6000L)
            }
            StoryKind.VIDEO -> {
                val v = VideoView(this)
                video = v
                content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                v.setVideoPath(store.mediaFile(story).absolutePath)
                v.setOnPreparedListener { mp ->
                    if (video !== v) return@setOnPreparedListener
                    start(mp.duration.toLong().coerceIn(1000L, StoryMedia.MAX_VIDEO_MS + 1000L))
                    if (!paused) v.start()
                }
                v.setOnErrorListener { _, _, _ -> start(3000L); true }
            }
        }
        PugStories.markSeen(this, account.accountId, story)
        updateSeenBy()
    }

    private fun start(duration: Long) {
        handler.removeCallbacks(tick)
        this.duration = duration.coerceAtLeast(1L)
        elapsed = 0L
        lastTick = SystemClock.uptimeMillis()
        running = true
        handler.post(tick)
    }

    private fun stopTimer() {
        running = false
        handler.removeCallbacks(tick)
    }

    private fun pause() {
        paused = true
        video?.pause()
    }

    private fun resume() {
        paused = false
        lastTick = SystemClock.uptimeMillis()
        video?.start()
    }

    private fun next() {
        if (index + 1 < stories.size) { index++; show(); return }
        if (!openOwner(ownerIndex + 1, fromEnd = false)) finish()
    }

    private fun previous() {
        if (index > 0) { index--; show(); return }
        if (!openOwner(ownerIndex - 1, fromEnd = true)) show()
    }

    private fun updateSeenBy() {
        val story = stories.getOrNull(index) ?: return
        if (!story.isMine) return
        seenBy.text = getString(R.string.story_seen_by_count, story.viewers.size)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Taps and holds over the whole story.
        val touch = View(this)
        var downX = 0f
        var downY = 0f
        var downTime = 0L
        touch.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; downTime = e.eventTime
                    if (replyField.hasFocus()) { hideKeyboard(); return@setOnTouchListener true }
                    pause()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (dy > 0) root.translationY = dy * 0.6f
                }
                MotionEvent.ACTION_UP -> {
                    val dy = e.rawY - downY
                    root.animate().translationY(0f).setDuration(150).start()
                    when {
                        dy > dp(140) -> { finish(); return@setOnTouchListener true }
                        e.eventTime - downTime < 300 && abs(e.rawX - downX) < dp(24) && abs(dy) < dp(24) -> {
                            paused = false
                            if (e.x < v.width / 3f) previous() else next()
                            v.performClick()
                        }
                        else -> resume()
                    }
                }
                MotionEvent.ACTION_CANCEL -> { root.translationY = 0f; resume() }
            }
            true
        }
        touch.contentDescription = getString(R.string.story_tap_hint)
        root.addView(touch, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(6), dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x99000000.toInt(), 0x00000000))
        }
        segments = SegmentsView(this)
        top.addView(segments, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)).apply { marginEnd = dp(4) })
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        avatar = ImageView(this)
        header.addView(avatar, LinearLayout.LayoutParams(dp(36), dp(36)))
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(10), 0) }
        name = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        time = TextView(this).apply { setTextColor(0xCCFFFFFF.toInt()); textSize = 12f }
        names.addView(name)
        names.addView(time)
        header.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(iconButton(R.drawable.baseline_close_24, R.string.story_close) { finish() })
        top.addView(header)
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(24), dp(12), dp(12))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0x99000000.toInt(), 0x00000000))
        }
        captionView = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 1f, 0x99000000.toInt())
            setPadding(dp(12), 0, dp(12), dp(12))
        }
        bottom.addView(captionView)

        ownBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        seenBy = pill(R.drawable.baseline_visibility_24, "") { showViewers() }
        ownBar.addView(seenBy, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        ownBar.addView(iconButton(R.drawable.baseline_add_24, R.string.story_add_title) {
            pause()
            StoriesBarAdapter.showAddSheet(this, account)
        })
        ownBar.addView(iconButton(R.drawable.baseline_lock_24, R.string.story_privacy_title) {
            startActivity(android.content.Intent(this, StoryPrivacyActivity::class.java)
                .putExtra(StoryPrivacyActivity.EXTRA_ACCOUNT, account.accountId))
        })
        ownBar.addView(iconButton(R.drawable.baseline_delete_24, R.string.story_delete) { confirmDelete() })
        bottom.addView(ownBar)

        replyBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val reactions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for (emoji in REACTIONS) {
            reactions.addView(TextView(this).apply {
                text = emoji
                textSize = 26f
                setPadding(dp(8), dp(4), dp(8), dp(8))
                contentDescription = getString(R.string.story_react, emoji)
                setOnClickListener { sendReply(emoji) }
            })
        }
        replyBar.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(reactions)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val replyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        replyField = EditText(this).apply {
            hint = getString(R.string.story_reply_hint)
            setHintTextColor(0xCCFFFFFF.toInt())
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 3
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat(); setColor(0x33000000); setStroke(dp(1), 0x99FFFFFF.toInt())
            }
            setOnFocusChangeListener { _, focused -> if (focused) pause() else resume() }
        }
        replyRow.addView(replyField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        replyRow.addView(iconButton(R.drawable.baseline_send_24, R.string.story_send_reply) {
            val text = replyField.text.toString().trim()
            if (text.isNotEmpty()) sendReply(text)
        })
        replyBar.addView(replyRow)
        bottom.addView(replyBar)
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            top.updatePadding(top = bars.top + dp(8))
            bottom.updatePadding(bottom = bars.bottom + dp(12))
            insets
        }
        setContentView(root)
        // Light icons over the dark story, in light mode too.
        androidx.core.view.WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    private fun iconButton(icon: Int, description: Int, onClick: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        setColorFilter(Color.WHITE)
        contentDescription = getString(description)
        val attrs = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
        background = attrs.getDrawable(0)
        attrs.recycle()
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { onClick() }
    }

    private fun pill(icon: Int, label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 14f
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(44)
        setPadding(dp(14), 0, dp(14), 0)
        compoundDrawablePadding = dp(8)
        ContextCompat.getDrawable(this@StoryViewerActivity, icon)?.mutate()?.let {
            it.setTint(Color.WHITE)
            it.setBounds(0, 0, dp(20), dp(20))
            setCompoundDrawablesRelative(it, null, null, null)
        }
        background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(0x55000000) }
        setOnClickListener { onClick() }
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(replyField.windowToken, 0)
        replyField.clearFocus()
    }

    private fun confirmDelete() {
        val story = stories.getOrNull(index) ?: return
        pause()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.story_delete_title)
            .setMessage(R.string.story_delete_message)
            .setPositiveButton(R.string.story_delete) { _, _ -> PugStories.delete(this, account.accountId, story) }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { resume() }
            .show()
    }

    /** Sends a reply to the poster, in your usual conversation with them. */
    private fun sendReply(text: String) {
        val story = stories.getOrNull(index) ?: return
        val owner = story.owner
        val label = when {
            story.caption.isNotBlank() -> "“" + story.caption.take(60) + "”"
            story.kind == StoryKind.TEXT -> "“" + story.text.take(60) + "”"
            story.kind == StoryKind.PHOTO -> getString(R.string.story_kind_photo)
            else -> getString(R.string.story_kind_video)
        }
        val message = "↪ " + getString(R.string.story_reply_quote, label) + "\n" + text
        val app = JamiApplication.instance ?: return
        val contact = account.getContact(owner) ?: return
        disposables.add(contact.conversationUri.firstOrError()
            .flatMap { uri -> app.mConversationFacade.startConversation(account.accountId, uri) }
            .flatMapCompletable { conversation ->
                app.mConversationFacade.sendTextMessage(conversation, conversation.uri, message)
            }
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe({
                Toast.makeText(this, R.string.story_reply_sent, Toast.LENGTH_SHORT).show()
            }) { Toast.makeText(this, R.string.story_reply_failed, Toast.LENGTH_SHORT).show() })
        replyField.setText("")
        hideKeyboard()
        resume()
    }

    private fun showViewers() {
        val story = stories.getOrNull(index) ?: return
        pause()
        val sheet = BottomSheetDialog(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, dp(24)) }
        list.addView(TextView(this).apply {
            text = getString(R.string.story_seen_by_count, story.viewers.size)
            textSize = 18f
            setTextColor(ContextCompat.getColor(this@StoryViewerActivity, R.color.text_primary))
            setPadding(dp(24), dp(8), dp(24), dp(12))
        })
        if (story.viewers.isEmpty()) {
            list.addView(TextView(this).apply {
                text = getString(if (StoryPrivacy.viewReceipts(this@StoryViewerActivity)) R.string.story_no_viewers else R.string.story_receipts_off)
                setTextColor(ContextCompat.getColor(this@StoryViewerActivity, R.color.text_secondary))
                textSize = 14f
                setPadding(dp(24), 0, dp(24), dp(12))
            })
        }
        for (viewer in story.viewers.sortedByDescending { it.time }) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60)
                setPadding(dp(24), dp(6), dp(24), dp(6))
            }
            val pic = ImageView(this)
            row.addView(pic, LinearLayout.LayoutParams(dp(40), dp(40)))
            val label = TextView(this).apply {
                textSize = 16f
                setTextColor(ContextCompat.getColor(this@StoryViewerActivity, R.color.text_primary))
                setPadding(dp(16), 0, dp(8), 0)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = StoryPeople.timeAgo(this@StoryViewerActivity, viewer.time)
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@StoryViewerActivity, R.color.text_secondary))
            })
            list.addView(row)
            val cached = people[viewer.uri]
            if (cached != null) { pic.setImageDrawable(cached.avatar); label.text = cached.name }
            else disposables.add(StoryPeople.load(this, account, viewer.uri).subscribe({ p ->
                people[viewer.uri] = p
                pic.setImageDrawable(p.avatar); label.text = p.name
            }) { label.text = Uri.fromId(viewer.uri).rawRingId.take(8) })
        }
        sheet.setContentView(ScrollView(this).apply { addView(list) })
        sheet.setOnDismissListener { resume() }
        sheet.show()
    }

    /** The bars at the top: one per story, the current one filling up. */
    class SegmentsView(context: Context) : View(context) {
        var count = 1
            set(value) { field = value.coerceAtLeast(1); invalidate() }
        var index = 0
            set(value) { field = value; invalidate() }
        var fraction = 0f
            set(value) { field = value; invalidate() }
        private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59FFFFFF }
        private val front = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val rect = RectF()
        private val gap = 4f * resources.displayMetrics.density

        override fun onDraw(canvas: Canvas) {
            val w = (width - gap * (count - 1)) / count
            val h = height.toFloat()
            val r = h / 2f
            for (i in 0 until count) {
                val x = i * (w + gap)
                rect.set(x, 0f, x + w, h)
                canvas.drawRoundRect(rect, r, r, back)
                val fill = when {
                    i < index -> 1f
                    i == index -> fraction
                    else -> 0f
                }
                if (fill > 0f) {
                    rect.set(x, 0f, x + w * fill, h)
                    canvas.drawRoundRect(rect, r, r, front)
                }
            }
        }
    }

    companion object {
        const val EXTRA_ACCOUNT = "account"
        const val EXTRA_OWNER = "owner"
        const val EXTRA_OWNERS = "owners"
        private val REACTIONS = arrayOf("❤️", "😂", "😮", "😢", "👏", "🔥")
    }
}
