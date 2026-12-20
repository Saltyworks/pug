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
package cx.ring.utils

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.DynamicDrawableSpan
import android.text.style.ImageSpan
import android.util.Log
import android.widget.TextView
import androidx.annotation.ChecksSdkIntAtLeast
import cx.ring.R
import java.text.BreakIterator

/**
 * Pug's animated emoji pack (Noto Emoji Animation, CC BY 4.0).
 *
 * Messages still carry the normal Unicode emoji, so anyone can read them. When Pug shows a
 * message made only of emoji, each emoji that has an animated version in the pack is drawn
 * animated instead of with the phone's emoji font.
 */
object PugAnimoji {
    private const val TAG = "PugAnimoji"
    private const val DIR = "animoji"

    /** Order shown in the Pug tab of the emoji picker. */
    private val ORDER = listOf(
        "1f60f", "1f644", "1f612", "1f60e", "1f928", "1f9d0", "1f624", "1f620", "1f621", "1f92c",
        "1f608", "1f47f", "1f480", "1f595", "1f485", "1f440", "1f92b", "1f910", "1f925", "1f921",
        "1f61c", "1f61d", "1f92a", "1f911", "1f913", "1f62e_200d_1f4a8", "1f636_200d_1f32b", "1f971",
        "1f634", "1f922", "1f92e", "1f92f", "1f975", "1f976", "1f97a", "1f62d", "1f602", "1f923",
        "1f618", "1f60d", "1f973", "1f929", "1f607", "1f47b", "1f4a9", "1f47d", "1f916", "1f648",
        "1f525", "1f4af", "1f4a5", "1f494", "2764", "1f44d", "1f44e", "1f44f", "1f64c", "1f91e",
        "1f918", "1f44a", "1f4aa", "1f64f", "1f483", "1f37f", "1f37b", "1f389"
    )

    @Volatile
    private var available: Set<String>? = null

    /** True when this phone can play the animated pack (Android 9 or newer). */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.P)
    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    private fun available(context: Context): Set<String> = available ?: synchronized(this) {
        available ?: try {
            (context.assets.list(DIR) ?: emptyArray())
                .filter { it.endsWith(".webp") }
                .map { it.removeSuffix(".webp") }
                .toSet()
        } catch (e: Exception) {
            Log.w(TAG, "Can't list animated emoji", e)
            emptySet()
        }.also { available = it }
    }

    /** Emoji in the pack, as Unicode text, in picker order. */
    fun emojis(context: Context): List<String> {
        val have = available(context)
        val ordered = ORDER.filter { it in have }
        return (ordered + (have - ordered.toSet()).sorted()).map { keyToEmoji(it) }
    }

    /** Key used for asset names: code points in hex, joined by '_', without variation selectors. */
    fun keyOf(emoji: CharSequence): String {
        val sb = StringBuilder()
        var i = 0
        val s = emoji.toString()
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            if (cp == 0xFE0F || cp == 0xFE0E) continue
            if (sb.isNotEmpty()) sb.append('_')
            sb.append(Integer.toHexString(cp))
        }
        return sb.toString()
    }

    private fun keyToEmoji(key: String): String {
        val sb = StringBuilder()
        for (part in key.split('_')) sb.appendCodePoint(part.toInt(16))
        // Emoji that default to text style need the emoji variation selector.
        if (key == "2764") sb.append('\uFE0F')
        return sb.toString()
    }

    /** Stops an animated emoji from [load]. */
    fun stop(drawable: Drawable?) {
        if (isSupported && drawable is AnimatedImageDrawable) drawable.stop()
    }

    fun has(context: Context, emoji: CharSequence): Boolean = keyOf(emoji) in available(context)

    /** Loads an animated emoji, already started. Null on older phones or when it's not in the pack. */
    fun load(context: Context, emoji: CharSequence): Drawable? {
        if (!isSupported) return null
        val key = keyOf(emoji)
        if (key !in available(context)) return null
        return try {
            val source = ImageDecoder.createSource(context.assets, "$DIR/$key.webp")
            ImageDecoder.decodeDrawable(source).also { if (it is AnimatedImageDrawable) it.start() }
        } catch (e: Exception) {
            Log.w(TAG, "Can't load animated emoji $key", e)
            null
        }
    }

    /**
     * Shows [text] in [view], drawing each emoji from the pack animated at [sizePx].
     * Falls back to plain text when nothing in [text] is in the pack.
     */
    fun setAnimatedText(view: TextView, text: CharSequence, sizePx: Int) {
        clear(view)
        if (!isSupported) {
            view.text = text
            return
        }
        val context = view.context
        val spannable = SpannableString(text)
        val callback = ViewCallback(view)
        val it = BreakIterator.getCharacterInstance()
        it.setText(text.toString())
        var start = it.first()
        var end = it.next()
        var found = false
        while (end != BreakIterator.DONE) {
            val drawable = load(context, text.subSequence(start, end))
            if (drawable != null) {
                drawable.setBounds(0, 0, sizePx, sizePx)
                drawable.callback = callback
                callback.drawables.add(drawable)
                spannable.setSpan(ImageSpan(drawable, DynamicDrawableSpan.ALIGN_BOTTOM), start, end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                found = true
            }
            start = end
            end = it.next()
        }
        if (found) {
            // Drawables only keep a weak reference to their callback, so the view keeps it.
            view.setTag(R.id.pug_animoji_callback, callback)
            view.text = spannable
        } else {
            view.text = text
        }
    }

    /** Stops any animated emoji that [setAnimatedText] put in [view]. */
    fun clear(view: TextView) {
        (view.getTag(R.id.pug_animoji_callback) as? ViewCallback)?.clear()
        view.setTag(R.id.pug_animoji_callback, null)
    }

    /** Redraws the text view when an animated emoji in it moves to its next frame. */
    private class ViewCallback(view: TextView) : Drawable.Callback {
        private val viewRef = java.lang.ref.WeakReference(view)
        private val handler = Handler(Looper.getMainLooper())
        val drawables = ArrayList<Drawable>()

        override fun invalidateDrawable(who: Drawable) {
            viewRef.get()?.invalidate()
        }

        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
            handler.postAtTime(what, who, `when`.coerceAtLeast(SystemClock.uptimeMillis()))
        }

        override fun unscheduleDrawable(who: Drawable, what: Runnable) {
            handler.removeCallbacks(what, who)
        }

        fun clear() {
            for (d in drawables) {
                stop(d)
                d.callback = null
                handler.removeCallbacksAndMessages(d)
            }
            drawables.clear()
        }
    }
}
