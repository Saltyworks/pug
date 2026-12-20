/*
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cx.ring.client

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.tabs.TabLayout
import cx.ring.R
import cx.ring.databinding.SheetPugEmojiBinding
import cx.ring.utils.PugAnimoji

/**
 * Emoji picker with two tabs: every emoji the phone has, and Pug's animated pack.
 * Picks go to [onPicked] when set, otherwise to a parent fragment that is a [Listener].
 */
class PugEmojiSheet : BottomSheetDialogFragment() {
    interface Listener {
        fun onPugEmojiPicked(emoji: String)
    }

    /** Set by callers that need the pick for something other than typing (reactions). */
    var onPicked: ((String) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A reaction sheet can't find its message again after the screen is rebuilt.
        if (savedInstanceState != null && onPicked == null && arguments?.getBoolean(ARG_REACTION) == true)
            dismissAllowingStateLoss()
    }

    private fun deliver(emoji: String) {
        val callback = onPicked
        if (callback != null) callback(emoji)
        else (parentFragment as? Listener ?: activity as? Listener)?.onPugEmojiPicked(emoji)
        dismiss()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val binding = SheetPugEmojiBinding.inflate(inflater, container, false)
        val context = inflater.context
        val pugEmojis = if (PugAnimoji.isSupported) PugAnimoji.emojis(context) else emptyList()

        binding.emojiAll.setOnEmojiPickedListener { deliver(it.emoji) }
        binding.emojiPug.layoutManager = GridLayoutManager(context, 6)
        binding.emojiPug.adapter = AnimojiAdapter(pugEmojis)

        val tabs = binding.emojiTabs
        tabs.addTab(tabs.newTab().setText(R.string.pug_emoji_tab_all))
        if (pugEmojis.isNotEmpty()) tabs.addTab(tabs.newTab().setText(R.string.pug_emoji_tab_pug))
        else tabs.isVisible = false
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                binding.emojiAll.isVisible = tab.position == 0
                binding.emojiPug.isVisible = tab.position == 1
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        return binding.root
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        (dialog as BottomSheetDialog).behavior.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
            // The emoji grids scroll; dragging the sheet would fight with them.
            isDraggable = false
        }
        return dialog
    }

    private inner class AnimojiHolder(val view: ImageView) : RecyclerView.ViewHolder(view) {
        var emoji: String? = null
        init {
            view.setOnClickListener { emoji?.let { deliver(it) } }
        }
    }

    private inner class AnimojiAdapter(private val emojis: List<String>) : RecyclerView.Adapter<AnimojiHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = AnimojiHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_pug_animoji, parent, false) as ImageView
        )

        override fun onBindViewHolder(holder: AnimojiHolder, position: Int) {
            val emoji = emojis[position]
            holder.emoji = emoji
            holder.view.contentDescription = emoji
            holder.view.setImageDrawable(PugAnimoji.load(holder.view.context, emoji))
        }

        override fun onViewRecycled(holder: AnimojiHolder) {
            PugAnimoji.stop(holder.view.drawable)
            holder.view.setImageDrawable(null)
        }

        override fun getItemCount() = emojis.size
    }

    companion object {
        const val TAG = "pugEmojiSheet"
        private const val ARG_REACTION = "reaction"

        /** A sheet whose pick is sent as a reaction rather than typed. */
        fun forReaction(onPicked: (String) -> Unit) = PugEmojiSheet().apply {
            arguments = bundleOf(ARG_REACTION to true)
            this.onPicked = onPicked
        }
    }
}
