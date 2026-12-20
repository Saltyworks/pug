/*
 *  Pug disappearing messages.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.Context
import android.util.Log
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.schedulers.Schedulers
import net.jami.model.Conversation
import net.jami.model.interaction.DataTransfer
import net.jami.model.interaction.Interaction
import net.jami.services.AccountService
import net.jami.services.ConversationFacade
import java.util.concurrent.TimeUnit

/**
 * A chat's timer is set by a normal message that carries the number of seconds in invisible
 * characters at its end, so it reaches every member over the chat's encrypted channel.
 * Messages sent after the timer was set disappear once it runs out: every Pug hides them,
 * and the sender's Pug deletes them for everyone.
 */
object PugDisappearing {
    private const val TAG = "PugDisappearing"
    private const val START = '\u2063'
    private const val ZERO = '\u200B'
    private const val ONE = '\u200C'
    private const val END = '\u2064'

    /** Timer choices in seconds; 0 is off. */
    val choices = longArrayOf(0, 30, 5 * 60, 60 * 60, 8 * 60 * 60, 24 * 60 * 60, 7 * 24 * 60 * 60, 28 * 24 * 60 * 60)

    private val requested = HashSet<String>()

    fun encode(seconds: Long): String =
        START + java.lang.Long.toBinaryString(seconds).map { if (it == '1') ONE else ZERO }.joinToString("") + END

    /** The timer a message sets, or null if it isn't a timer message. */
    fun parse(body: String?): Long? {
        if (body == null) return null
        val s = body.lastIndexOf(START)
        if (s < 0 || !body.endsWith(END)) return null
        val bits = body.substring(s + 1, body.length - 1)
        if (bits.isEmpty() || bits.any { it != ZERO && it != ONE }) return null
        return bits.fold(0L) { acc, c -> acc * 2 + if (c == ONE) 1 else 0 }
    }

    fun isTimerMessage(i: Interaction) = parse(i.body) != null

    data class Timer(val seconds: Long, val since: Long)

    /** The latest timer in a list of messages, sorted or not. */
    fun timerOf(interactions: Collection<Interaction>): Timer? {
        var best: Interaction? = null
        var bestSeconds = 0L
        for (i in interactions) {
            val sec = parse(i.body) ?: continue
            if (best == null || i.timestamp >= best.timestamp) { best = i; bestSeconds = sec }
        }
        return best?.let { if (bestSeconds > 0) Timer(bestSeconds, it.timestamp) else null }
    }

    fun isExpired(timer: Timer?, i: Interaction, now: Long = System.currentTimeMillis()): Boolean {
        if (timer == null || isTimerMessage(i)) return false
        if (i.timestamp < timer.since) return false
        if (i.type != Interaction.InteractionType.TEXT && i !is DataTransfer) return false
        return i.timestamp + timer.seconds * 1000 <= now
    }

    fun label(context: Context, seconds: Long): String {
        val r = context.resources
        return when {
            seconds <= 0 -> context.getString(R.string.pug_disappear_off)
            seconds < 60 -> r.getQuantityString(R.plurals.pug_disappear_seconds, seconds.toInt(), seconds.toInt())
            seconds < 3600 -> (seconds / 60).toInt().let { r.getQuantityString(R.plurals.pug_disappear_minutes, it, it) }
            seconds < 86400 -> (seconds / 3600).toInt().let { r.getQuantityString(R.plurals.pug_disappear_hours, it, it) }
            seconds % (7 * 86400) == 0L -> (seconds / (7 * 86400)).toInt().let { r.getQuantityString(R.plurals.pug_disappear_weeks, it, it) }
            else -> (seconds / 86400).toInt().let { r.getQuantityString(R.plurals.pug_disappear_days, it, it) }
        }
    }

    /** The text of a timer message, readable in other apps too. */
    fun messageText(context: Context, seconds: Long): String =
        (if (seconds > 0) context.getString(R.string.pug_disappear_set, label(context, seconds))
         else context.getString(R.string.pug_disappear_turned_off)) + encode(seconds)

    fun showPicker(context: Context, current: Long, send: (String) -> Unit) {
        val labels = choices.map { label(context, it) }.toTypedArray()
        val selected = choices.indexOf(current).coerceAtLeast(0)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_disappear_title)
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                dialog.dismiss()
                if (choices[which] != current) send(messageText(context, choices[which]))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Deletes, for everyone, the expired messages this phone sent in a chat. */
    fun deleteOwnExpired(facade: ConversationFacade, conversation: Conversation, interactions: Collection<Interaction>) {
        if (!conversation.isSwarm) return
        val timer = timerOf(interactions) ?: return
        val now = System.currentTimeMillis()
        for (i in interactions) {
            if (i.isIncoming || !isExpired(timer, i, now)) continue
            val id = i.messageId ?: continue
            if (i.body.isNullOrEmpty() && i !is DataTransfer) continue
            synchronized(requested) { if (!requested.add(id)) continue }
            try {
                facade.deleteConversationItem(conversation, i)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to delete an expired message", e)
            }
        }
    }

    /** Deletes, for everyone, the view-once files this phone sent that the other side has opened. */
    fun deleteOpenedViewOnce(facade: ConversationFacade, conversation: Conversation, interactions: Collection<Interaction>) {
        if (!conversation.isSwarm) return
        val acked = interactions.filter { it.isIncoming }.mapNotNull { PugViewOnce.ackedId(it) }.toSet()
        if (acked.isEmpty()) return
        for (i in interactions) {
            val id = i.messageId ?: continue
            if (i.isIncoming || id !in acked || i !is DataTransfer) continue
            if (!PugViewOnce.firstTime("ack:$id")) continue
            try { facade.deleteConversationItem(conversation, i) } catch (e: Exception) { Log.w(TAG, "Unable to delete an opened view-once file", e) }
        }
    }

    /** While Pug runs, regularly deletes expired messages it sent in loaded chats. */
    fun install(accountService: AccountService, facade: ConversationFacade) {
        Observable.interval(1, 1, TimeUnit.MINUTES, Schedulers.io())
            .subscribe({
                try {
                    for (account in accountService.observableAccountList.blockingFirst()) {
                        for (conversation in account.getConversations()) {
                            if (!conversation.isSwarm) continue
                            val history = conversation.sortedHistory.blockingGet()
                            deleteOwnExpired(facade, conversation, history)
                            deleteOpenedViewOnce(facade, conversation, history)
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Sweep failed", e)
                }
            }) { e -> Log.w(TAG, "Sweep stopped", e) }
    }
}
