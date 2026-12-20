/*
 *  Pug view-once photos and voice notes.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.Context
import android.content.Intent
import android.widget.Toast
import cx.ring.R
import cx.ring.applock.PugViewOnceActivity
import net.jami.model.interaction.DataTransfer
import net.jami.model.interaction.Interaction
import java.io.File

/**
 * A view-once file is sent with a name that starts with [PREFIX]. The receiver can open it once,
 * in a screen that blocks screenshots. Then its copy is deleted, and it tells the sender, in an
 * invisible message, so the sender's Pug deletes the message for everyone.
 */
object PugViewOnce {
    const val PREFIX = "pugonce_"
    private const val START = '\u2063'
    private const val END = '\u2064'
    private const val ZERO = '\u200B'
    private const val ONE = '\u200C'
    private const val TAG_ACK = "o:"

    @Volatile
    var armed = false
        private set

    private val pending = HashMap<Long, () -> Unit>()
    private var nextId = 1L
    private val handled = HashSet<String>()

    fun toggle(context: Context) {
        armed = !armed
        Toast.makeText(context, if (armed) R.string.pug_once_armed else R.string.pug_once_disarmed, Toast.LENGTH_LONG).show()
    }

    private fun isOnceMedia(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "webp", "heic", "gif", "m4a", "ogg", "opus", "aac", "mp3", "wav", "amr", "3gp", "webm")
    }

    /** Gives the next photo or voice note a view-once name. Used by the file-sending code. */
    fun mapOutgoingName(name: String): String {
        if (!armed || !isOnceMedia(name)) return name
        armed = false
        return PREFIX + name
    }

    fun isViewOnce(file: DataTransfer): Boolean =
        (file.displayName.startsWith(PREFIX)) || (file.body?.startsWith(PREFIX) == true)

    fun isAudio(file: DataTransfer): Boolean = file.isAudio ||
        file.displayName.substringAfterLast('.', "").lowercase() in setOf("m4a", "ogg", "opus", "aac", "mp3", "wav", "amr", "3gp", "webm")

    private fun encode(text: String): String = START + text.toByteArray().joinToString("") { b ->
        (0 until 8).map { bit -> if ((b.toInt() shr (7 - bit)) and 1 == 1) ONE else ZERO }.joinToString("")
    } + END

    private fun decode(body: String?): String? {
        if (body == null || !body.startsWith(START) || !body.endsWith(END)) return null
        val bits = body.substring(1, body.length - 1)
        if (bits.isEmpty() || bits.length % 8 != 0 || bits.any { it != ZERO && it != ONE }) return null
        return String(ByteArray(bits.length / 8) { i ->
            bits.substring(i * 8, i * 8 + 8).fold(0) { acc, c -> acc * 2 + if (c == ONE) 1 else 0 }.toByte()
        })
    }

    /** The invisible message that says a view-once file was opened. */
    fun ackText(messageId: String) = encode(TAG_ACK + messageId)

    /** The message id an acknowledgement refers to, if this message is one. */
    fun ackedId(i: Interaction): String? = decode(i.body)?.takeIf { it.startsWith(TAG_ACK) }?.substring(TAG_ACK.length)

    /** Marks a message as handled once, to avoid repeating work. */
    fun firstTime(key: String): Boolean = synchronized(handled) { handled.add(key) }

    fun open(context: Context, file: File, audio: Boolean, onDone: () -> Unit) {
        if (!file.exists()) return
        val id = synchronized(pending) { nextId++.also { pending[it] = onDone } }
        context.startActivity(Intent(context, PugViewOnceActivity::class.java)
            .putExtra(PugViewOnceActivity.EXTRA_PATH, file.absolutePath)
            .putExtra(PugViewOnceActivity.EXTRA_AUDIO, audio)
            .putExtra(PugViewOnceActivity.EXTRA_ID, id))
    }

    fun finished(id: Long) {
        synchronized(pending) { pending.remove(id) }?.invoke()
    }
}
