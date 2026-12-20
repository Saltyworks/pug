/*
 *  Pug stories: who can see your stories.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.stories

import android.content.Context
import androidx.core.content.edit
import net.jami.model.Account
import net.jami.model.Contact

object StoryPrivacy {
    enum class Mode { ALL, EXCEPT, ONLY }

    private const val PREFS = "pug_story_privacy"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun mode(context: Context, accountId: String): Mode =
        try {
            Mode.valueOf(prefs(context).getString("mode_$accountId", null) ?: Mode.ALL.name)
        } catch (e: IllegalArgumentException) {
            Mode.ALL
        }

    /** The contacts left out (for [Mode.EXCEPT]) or chosen (for [Mode.ONLY]). */
    fun list(context: Context, accountId: String, mode: Mode): Set<String> =
        prefs(context).getStringSet("list_${mode.name}_$accountId", null)?.toSet() ?: emptySet()

    fun set(context: Context, accountId: String, mode: Mode, list: Set<String>) {
        prefs(context).edit {
            putString("mode_$accountId", mode.name)
            putStringSet("list_${mode.name}_$accountId", list)
        }
    }

    /** Whether viewers tell the poster that they saw a story, and see who saw theirs. */
    fun viewReceipts(context: Context): Boolean = prefs(context).getBoolean("view_receipts", true)

    fun setViewReceipts(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean("view_receipts", enabled) }
    }

    /** Confirmed, unblocked contacts of [account]. */
    fun contacts(account: Account): List<Contact> =
        account.contacts.values.filter { !it.isUser && !it.isBlocked && it.status == Contact.Status.CONFIRMED }

    /** The IDs of the contacts who may see your stories now. */
    fun audience(context: Context, account: Account): Set<String> {
        val all = contacts(account).map { it.uri.rawRingId }.toSet()
        return when (val mode = mode(context, account.accountId)) {
            Mode.ALL -> all
            Mode.EXCEPT -> all - list(context, account.accountId, mode)
            Mode.ONLY -> all.intersect(list(context, account.accountId, mode))
        }
    }
}
