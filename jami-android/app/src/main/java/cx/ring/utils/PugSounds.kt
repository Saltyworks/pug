/*
 *  Pug message sounds.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.util.Log
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R

/**
 * Pug plays the message sound itself, so it can be picked in Settings and per chat.
 * The message notification channel is silent; quiet modes on the phone are respected.
 */
object PugSounds {
    private const val TAG = "PugSounds"
    private const val PREFS = "pug_sounds"
    private const val KEY_DEFAULT = "message_sound"
    private const val KEY_CHAT = "chat_"
    /** Stored value meaning "use the app-wide choice" for a chat. */
    const val INHERIT = ""
    const val SYSTEM = "system"
    const val SILENT = "silent"

    /** Sound id to label. */
    private val sounds = listOf(
        "pop" to R.string.pug_sound_pop,
        "ding" to R.string.pug_sound_ding,
        "chirp" to R.string.pug_sound_chirp,
        "bubble" to R.string.pug_sound_bubble,
        "twinkle" to R.string.pug_sound_twinkle,
        "knock" to R.string.pug_sound_knock,
        "blip" to R.string.pug_sound_blip,
        "chime" to R.string.pug_sound_chime,
    )

    private val playedIds = LinkedHashSet<String>()
    private var player: MediaPlayer? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun appSound(context: Context): String = prefs(context).getString(KEY_DEFAULT, "pop") ?: "pop"
    fun chatSound(context: Context, chatKey: String): String = prefs(context).getString(KEY_CHAT + chatKey, INHERIT) ?: INHERIT

    private fun label(context: Context, id: String): String = when (id) {
        SYSTEM -> context.getString(R.string.pug_sound_system)
        SILENT -> context.getString(R.string.pug_sound_silent)
        else -> sounds.firstOrNull { it.first == id }?.let { context.getString(it.second) } ?: context.getString(R.string.pug_sound_system)
    }

    fun appLabel(context: Context) = label(context, appSound(context))

    private fun uriFor(context: Context, id: String): Uri? = when (id) {
        SILENT -> null
        SYSTEM -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        else -> {
            // Direct references, so the release build keeps every sound file.
            val res = when (id) {
                "pop" -> R.raw.pug_msg_pop
                "ding" -> R.raw.pug_msg_ding
                "chirp" -> R.raw.pug_msg_chirp
                "bubble" -> R.raw.pug_msg_bubble
                "twinkle" -> R.raw.pug_msg_twinkle
                "knock" -> R.raw.pug_msg_knock
                "blip" -> R.raw.pug_msg_blip
                "chime" -> R.raw.pug_msg_chime
                else -> 0
            }
            if (res == 0) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            else Uri.parse("android.resource://${context.packageName}/$res")
        }
    }

    /** Plays the sound for a new message in this chat, once per message. */
    fun playForMessage(context: Context, chatKey: String, messageId: String?) {
        if (messageId != null) {
            synchronized(playedIds) {
                if (!playedIds.add(messageId)) return
                if (playedIds.size > 200) playedIds.remove(playedIds.first())
            }
        }
        val chat = chatSound(context, chatKey)
        val id = if (chat == INHERIT) appSound(context) else chat
        if (!allowedNow(context)) return
        uriFor(context, id)?.let { play(context, it) }
    }

    private fun allowedNow(context: Context): Boolean {
        val audio = context.getSystemService(AudioManager::class.java) ?: return false
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return false
        val nm = context.getSystemService(NotificationManager::class.java) ?: return true
        return nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
            || nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    @Synchronized
    private fun play(context: Context, uri: Uri) {
        try {
            player?.release()
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                setDataSource(context.applicationContext, uri)
                setOnCompletionListener { it.release(); if (player === it) player = null }
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to play message sound", e)
        }
    }

    private fun showPicker(context: Context, ids: List<String>, current: String, title: Int, onPick: (String) -> Unit) {
        val labels = ids.map { if (it == INHERIT) context.getString(R.string.pug_sound_app_default, appLabel(context)) else label(context, it) }
        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), ids.indexOf(current).coerceAtLeast(0)) { _, which ->
                val id = ids[which]
                uriFor(context, if (id == INHERIT) appSound(context) else id)?.let { play(context, it) }
                onPick(id)
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    fun showAppPicker(context: Context, onChanged: () -> Unit) {
        val ids = sounds.map { it.first } + listOf(SYSTEM, SILENT)
        showPicker(context, ids, appSound(context), R.string.pug_sound_title) {
            prefs(context).edit().putString(KEY_DEFAULT, it).apply()
            onChanged()
        }
    }

    fun showChatPicker(context: Context, chatKey: String) {
        val ids = listOf(INHERIT) + sounds.map { it.first } + listOf(SYSTEM, SILENT)
        showPicker(context, ids, chatSound(context, chatKey), R.string.pug_sound_chat_title) {
            prefs(context).edit().putString(KEY_CHAT + chatKey, it).apply()
        }
    }
}
