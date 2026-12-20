/*
 *  Pug pinned chats and chat folders.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.Context
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import net.jami.model.Conversation
import org.json.JSONArray
import org.json.JSONObject

/** Pinned chats and folders are kept on this phone only. */
object PugChatFolders {
    private const val PREFS = "pug_folders"
    private const val KEY_PINNED = "pinned"
    private const val KEY_FOLDERS = "folders"
    private const val KEY_CURRENT = "current"
    const val MAX_PINNED = 5

    /** Built-in folders; custom folders use their own name. */
    const val ALL = "@all"
    const val UNREAD = "@unread"
    const val GROUPS = "@groups"
    const val PERSONAL = "@personal"

    /** Tells the chat list to redraw after a change. */
    var onChanged: (() -> Unit)? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun key(c: Conversation) = c.accountId + "," + c.uri.uri

    fun pinned(context: Context): List<String> {
        val arr = try { JSONArray(prefs(context).getString(KEY_PINNED, "[]")) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.getString(it) }
    }

    fun isPinned(context: Context, c: Conversation) = key(c) in pinned(context)

    fun togglePin(context: Context, c: Conversation) {
        val list = pinned(context).toMutableList()
        val k = key(c)
        if (!list.remove(k)) {
            if (list.size >= MAX_PINNED) {
                Toast.makeText(context, context.getString(R.string.pug_pin_limit, MAX_PINNED), Toast.LENGTH_SHORT).show()
                return
            }
            list.add(0, k)
        }
        prefs(context).edit().putString(KEY_PINNED, JSONArray(list).toString()).apply()
        onChanged?.invoke()
    }

    /** Custom folder name to chat keys. */
    fun folders(context: Context): Map<String, Set<String>> {
        val obj = try { JSONObject(prefs(context).getString(KEY_FOLDERS, "{}")) } catch (e: Exception) { JSONObject() }
        return obj.keys().asSequence().associateWith { name ->
            val arr = obj.optJSONArray(name) ?: JSONArray()
            (0 until arr.length()).map { arr.getString(it) }.toSet()
        }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
    }

    private fun saveFolders(context: Context, folders: Map<String, Set<String>>) {
        val obj = JSONObject()
        folders.forEach { (name, keys) -> obj.put(name, JSONArray(keys.toList())) }
        prefs(context).edit().putString(KEY_FOLDERS, obj.toString()).apply()
    }

    fun current(context: Context): String = prefs(context).getString(KEY_CURRENT, ALL) ?: ALL
    fun setCurrent(context: Context, folder: String) {
        prefs(context).edit().putString(KEY_CURRENT, folder).apply()
        onChanged?.invoke()
    }

    fun label(context: Context, folder: String): String = when (folder) {
        ALL -> context.getString(R.string.pug_folder_all)
        UNREAD -> context.getString(R.string.pug_folder_unread)
        GROUPS -> context.getString(R.string.pug_folder_groups)
        PERSONAL -> context.getString(R.string.pug_folder_personal)
        else -> folder
    }

    /** All folder ids in display order, for a tab or chip row. */
    fun allFolders(context: Context): List<String> = listOf(ALL, UNREAD, GROUPS, PERSONAL) + folders(context).keys

    /** Pinned chats first, then only the chats in the current folder. */
    fun apply(context: Context, list: List<Conversation>): List<Conversation> {
        val folder = current(context)
        val custom = folders(context)[folder]
        val filtered = list.filter { c ->
            when (folder) {
                ALL -> true
                UNREAD -> c.unreadTextMessages.isNotEmpty()
                GROUPS -> c.isGroup()
                PERSONAL -> !c.isGroup()
                else -> custom?.contains(key(c)) ?: true
            }
        }
        val pins = pinned(context)
        if (pins.isEmpty()) return filtered
        val (top, rest) = filtered.partition { key(it) in pins }
        return top.sortedBy { pins.indexOf(key(it)) } + rest
    }

    private fun askName(context: Context, title: Int, onName: (String) -> Unit) {
        val input = EditText(context).apply { setHint(R.string.pug_folder_name); setSingleLine() }
        val pad = (20 * context.resources.displayMetrics.density).toInt()
        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(FrameLayout(context).apply { setPadding(pad, pad / 2, pad, 0); addView(input) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim().take(24)
                if (name.isNotEmpty() && !name.startsWith("@")) onName(name)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Puts a chat in folders, or creates a new folder for it. */
    fun showMoveToFolder(context: Context, c: Conversation) {
        val folders = folders(context)
        val names = folders.keys.toList()
        val k = key(c)
        val checked = names.map { folders[it]?.contains(k) == true }.toBooleanArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_folder_move)
            .setMultiChoiceItems(names.toTypedArray(), checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val updated = folders.toMutableMap()
                names.forEachIndexed { i, name ->
                    updated[name] = (updated[name] ?: emptySet()).let { if (checked[i]) it + k else it - k }
                }
                saveFolders(context, updated)
                onChanged?.invoke()
            }
            .setNeutralButton(R.string.pug_folder_new) { _, _ ->
                askName(context, R.string.pug_folder_new) { name ->
                    saveFolders(context, folders + (name to ((folders[name] ?: emptySet()) + k)))
                    onChanged?.invoke()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Picks which folder the chat list shows, and lets the user add or delete folders. */
    fun showFolderPicker(context: Context) {
        val ids = allFolders(context)
        val labels = ids.map { label(context, it) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_folders)
            .setSingleChoiceItems(labels, ids.indexOf(current(context)).coerceAtLeast(0)) { d, which ->
                d.dismiss(); setCurrent(context, ids[which])
            }
            .setNeutralButton(R.string.pug_folder_new) { _, _ ->
                askName(context, R.string.pug_folder_new) { name ->
                    saveFolders(context, folders(context) + (name to emptySet()))
                    setCurrent(context, name)
                }
            }
            .setNegativeButton(R.string.pug_folder_delete) { _, _ -> showDeleteFolder(context) }
            .show()
    }

    private fun showDeleteFolder(context: Context) {
        val names = folders(context).keys.toList()
        if (names.isEmpty()) return
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_folder_delete)
            .setItems(names.toTypedArray()) { _, which ->
                saveFolders(context, folders(context) - names[which])
                if (current(context) == names[which]) setCurrent(context, ALL) else onChanged?.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
