/*
 *  Pug stories: the row of story rings above the conversations.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.content.Context
import android.content.Intent
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import cx.ring.R
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.disposables.Disposable
import net.jami.model.Account
import java.util.concurrent.TimeUnit

/**
 * A one-item adapter, put above the conversation list with a ConcatAdapter.
 * The item is a horizontal row: your story first, then contacts with
 * stories, those you have not watched yet first.
 */
class StoriesBarAdapter(private val context: Context) : RecyclerView.Adapter<StoriesBarAdapter.BarHolder>() {
    private val disposables = CompositeDisposable()
    private var storeDisposable: Disposable? = null
    private var account: Account? = null
    private val rings = RingsAdapter()
    private val people = HashMap<String, StoryPerson>()

    class Ring(val owner: String, val count: Int, val unseen: Int, val latest: Long)

    init {
        setHasStableIds(true)
        disposables.add(io.reactivex.rxjava3.core.Observable.interval(1, TimeUnit.MINUTES)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe { refresh() })
    }

    fun setAccount(account: Account?) {
        if (account?.accountId == this.account?.accountId) return
        this.account = account
        people.clear()
        storeDisposable?.dispose()
        storeDisposable = null
        if (account == null || !account.isJami) {
            rings.submit(emptyList())
            return
        }
        storeDisposable = PugStories.store(context, account.accountId).updates
            .throttleLatest(300, TimeUnit.MILLISECONDS, true)
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe { refresh() }
    }

    fun dispose() {
        storeDisposable?.dispose()
        disposables.clear()
    }

    private fun refresh() {
        val account = account ?: return
        val mine = PugStories.store(context, account.accountId).mine()
        rings.submit(listOf(Ring("", mine.size, mine.size, mine.maxOfOrNull { it.created } ?: 0L)) + otherRings(account))
    }

    override fun getItemId(position: Int) = 0x5707L
    override fun getItemCount() = 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BarHolder {
        val list = RecyclerView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            layoutManager = LinearLayoutManager(parent.context, LinearLayoutManager.HORIZONTAL, false)
            val p = dp(parent.context, 10)
            setPadding(p, dp(parent.context, 8), p, dp(parent.context, 6))
            clipToPadding = false
            adapter = rings
            contentDescription = parent.context.getString(R.string.story_row_description)
        }
        return BarHolder(list)
    }

    override fun onBindViewHolder(holder: BarHolder, position: Int) {
        refresh()
    }

    class BarHolder(view: View) : RecyclerView.ViewHolder(view)

    private inner class RingsAdapter : RecyclerView.Adapter<RingHolder>() {
        private var items: List<Ring> = emptyList()

        fun submit(list: List<Ring>) {
            items = list
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RingHolder {
            val c = parent.context
            val ring = StoryRingView(c).apply {
                layoutParams = LinearLayout.LayoutParams(dp(c, 68), dp(c, 68))
            }
            val name = TextView(c).apply {
                layoutParams = LinearLayout.LayoutParams(dp(c, 74), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 4) }
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                textSize = 12f
                setTextColor(ContextCompat.getColor(c, R.color.text_primary))
            }
            val cell = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setPadding(dp(c, 2), 0, dp(c, 2), 0)
                isClickable = true
                isFocusable = true
                val attrs = c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
                background = attrs.getDrawable(0)
                attrs.recycle()
                addView(ring)
                addView(name)
            }
            return RingHolder(cell, ring, name)
        }

        override fun onBindViewHolder(holder: RingHolder, position: Int) {
            val item = items[position]
            val account = account ?: return
            val c = holder.itemView.context
            holder.owner = item.owner
            holder.ring.segments = item.count
            holder.ring.unseen = item.unseen
            holder.ring.showAdd = item.owner.isEmpty()
            holder.name.setTextColor(ContextCompat.getColor(c, if (item.unseen > 0 || item.owner.isEmpty()) R.color.text_primary else R.color.text_secondary))
            val known = people[item.owner]
            if (known != null) {
                holder.ring.avatar = known.avatar
                holder.name.text = if (item.owner.isEmpty()) c.getString(R.string.story_my_story) else known.name
            } else {
                holder.ring.avatar = null
                holder.name.text = if (item.owner.isEmpty()) c.getString(R.string.story_my_story) else ""
                disposables.add(StoryPeople.load(c, account, item.owner).subscribe({ person ->
                    people[item.owner] = person
                    if (holder.owner == item.owner) {
                        holder.ring.avatar = person.avatar
                        if (item.owner.isNotEmpty()) holder.name.text = person.name
                    }
                }) {})
            }
            holder.itemView.contentDescription = if (item.owner.isEmpty()) c.getString(R.string.story_my_story) else holder.name.text
            holder.itemView.setOnClickListener {
                if (item.owner.isEmpty() && item.count == 0) showAddSheet(c, account)
                else openViewer(c, account, item.owner)
            }
            holder.itemView.setOnLongClickListener {
                if (item.owner.isEmpty()) showAddSheet(c, account)
                item.owner.isEmpty()
            }
        }
    }

    private fun openViewer(c: Context, account: Account, owner: String) {
        val owners = if (owner.isEmpty()) arrayListOf("") else ArrayList(otherRings(account).map { it.owner })
        c.startActivity(Intent(c, StoryViewerActivity::class.java)
            .putExtra(StoryViewerActivity.EXTRA_ACCOUNT, account.accountId)
            .putExtra(StoryViewerActivity.EXTRA_OWNER, owner)
            .putStringArrayListExtra(StoryViewerActivity.EXTRA_OWNERS, owners))
    }

    private fun otherRings(account: Account): List<Ring> {
        // Only contacts' stories are ever kept; hide those of people blocked since.
        return PugStories.store(context, account.accountId).byOwner()
            .filterKeys { account.getContact(it)?.isBlocked != true }
            .map { (owner, list) -> Ring(owner, list.size, list.count { !it.seen }, list.maxOf { it.created }) }
            .sortedWith(compareByDescending<Ring> { it.unseen > 0 }.thenByDescending { it.latest })
    }

    private class RingHolder(view: View, val ring: StoryRingView, val name: TextView) : RecyclerView.ViewHolder(view) {
        var owner: String? = null
    }

    companion object {
        fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

        /** The sheet with the ways to post a story, and story privacy. */
        fun showAddSheet(c: Context, account: Account) {
            val sheet = BottomSheetDialog(c)
            val box = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(c, 12), 0, dp(c, 20))
            }
            box.addView(TextView(c).apply {
                text = c.getString(R.string.story_add_title)
                textSize = 18f
                setTextColor(ContextCompat.getColor(c, R.color.text_primary))
                setPadding(dp(c, 24), dp(c, 8), dp(c, 24), dp(c, 12))
            })
            fun row(icon: Int, label: Int, action: () -> Unit) {
                box.addView(TextView(c).apply {
                    text = c.getString(label)
                    textSize = 16f
                    setTextColor(ContextCompat.getColor(c, R.color.text_primary))
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = dp(c, 56)
                    setPadding(dp(c, 24), 0, dp(c, 24), 0)
                    compoundDrawablePadding = dp(c, 20)
                    ContextCompat.getDrawable(c, icon)?.mutate()?.let { d ->
                        d.setTint(ContextCompat.getColor(c, R.color.accent))
                        setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null)
                    }
                    val attrs = c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
                    background = attrs.getDrawable(0)
                    attrs.recycle()
                    setOnClickListener { sheet.dismiss(); action() }
                })
            }
            fun compose(mode: String) = c.startActivity(Intent(c, StoryComposerActivity::class.java)
                .putExtra(StoryComposerActivity.EXTRA_ACCOUNT, account.accountId)
                .putExtra(StoryComposerActivity.EXTRA_MODE, mode))
            row(R.drawable.baseline_photo_camera_24, R.string.story_add_camera) { compose(StoryComposerActivity.MODE_CAMERA) }
            row(R.drawable.baseline_videocam_24, R.string.story_add_video) { compose(StoryComposerActivity.MODE_VIDEO) }
            row(R.drawable.baseline_insert_photo_24, R.string.story_add_gallery) { compose(StoryComposerActivity.MODE_GALLERY) }
            row(R.drawable.baseline_text_fields_24, R.string.story_add_text) { compose(StoryComposerActivity.MODE_TEXT) }
            row(R.drawable.baseline_lock_24, R.string.story_privacy_title) {
                c.startActivity(Intent(c, StoryPrivacyActivity::class.java).putExtra(StoryPrivacyActivity.EXTRA_ACCOUNT, account.accountId))
            }
            sheet.setContentView(box)
            sheet.show()
        }
    }
}
