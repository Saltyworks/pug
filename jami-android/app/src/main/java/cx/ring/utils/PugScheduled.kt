/*
 *  Pug scheduled messages.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.Log
import android.widget.EditText
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import cx.ring.application.JamiApplication
import net.jami.model.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Messages written now and sent at a chosen time. They are kept on this phone and sent by Pug
 * when the time comes, if the phone is on. Missed ones are sent the next time Pug starts.
 */
object PugScheduled {
    private const val TAG = "PugScheduled"
    private const val PREFS = "pug_scheduled"
    private const val KEY_LIST = "list"

    data class Item(val id: String, val accountId: String, val conversation: String, val text: String, val time: Long)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun all(context: Context): List<Item> {
        val arr = try { JSONArray(prefs(context).getString(KEY_LIST, "[]")) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let {
            Item(it.optString("id"), it.optString("account"), it.optString("conv"), it.optString("text"), it.optLong("time"))
        } }.sortedBy { it.time }
    }

    @Synchronized
    private fun save(context: Context, items: List<Item>) {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("id", it.id).put("account", it.accountId).put("conv", it.conversation).put("text", it.text).put("time", it.time)) }
        prefs(context).edit().putString(KEY_LIST, arr.toString()).commit()
    }

    fun forChat(context: Context, accountId: String, conversation: String) =
        all(context).filter { it.accountId == accountId && it.conversation == conversation }

    private fun add(context: Context, item: Item) { save(context, all(context) + item); schedule(context) }
    fun remove(context: Context, id: String) { save(context, all(context).filter { it.id != id }); schedule(context) }

    /** Sets one alarm for the next message due. */
    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(context, 11, Intent(context, Receiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val next = all(context).minOfOrNull { it.time }
        if (next == null) { am.cancel(pi); return }
        val at = maxOf(next, System.currentTimeMillis() + 1000)
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            Thread { try { sendDue(context.applicationContext) } finally { result.finish() } }.start()
        }
    }

    /** Sends every message whose time has come. Call from a background thread. */
    fun sendDue(context: Context) {
        val app = JamiApplication.instance ?: return
        val due = all(context).filter { it.time <= System.currentTimeMillis() }
        for (item in due) {
            try {
                val account = app.mAccountService.observableAccountList
                    .map { list -> list.firstOrNull { it.accountId == item.accountId } ?: throw NoSuchElementException() }
                    .retryWhen { it.delay(3, TimeUnit.SECONDS) }
                    .timeout(60, TimeUnit.SECONDS)
                    .blockingFirst()
                val conversation = account.getByUri(Uri.fromString(item.conversation))
                if (conversation == null) { remove(context, item.id); continue }
                app.mConversationFacade.sendTextMessage(conversation, conversation.uri, item.text).blockingAwait()
                remove(context, item.id)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to send a scheduled message", e)
            }
        }
        schedule(context)
    }

    /** Asks for the text, then the date and time. */
    fun showComposer(context: Context, accountId: String, conversation: String, prefill: String? = null, onDone: () -> Unit = {}) {
        val input = EditText(context).apply {
            setText(prefill ?: "")
            setHint(R.string.pug_schedule_hint)
            minLines = 2
        }
        val pad = (20 * context.resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(context).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_schedule_title)
            .setView(box)
            .setPositiveButton(R.string.pug_schedule_pick_time) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) return@setPositiveButton
                pickTime(context) { time ->
                    add(context, Item(UUID.randomUUID().toString(), accountId, conversation, text, time))
                    Toast.makeText(context, context.getString(R.string.pug_schedule_done, when_(context, time)), Toast.LENGTH_LONG).show()
                    onDone()
                }
            }
            .setNeutralButton(R.string.pug_schedule_list) { _, _ -> showList(context, accountId, conversation) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun when_(context: Context, time: Long) = DateUtils.formatDateTime(context, time,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY)

    private fun pickTime(context: Context, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0) }
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min ->
                val picked = Calendar.getInstance().apply { set(y, m, d, h, min, 0) }.timeInMillis
                if (picked <= System.currentTimeMillis())
                    Toast.makeText(context, R.string.pug_schedule_past, Toast.LENGTH_LONG).show()
                else onPicked(picked)
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), DateFormat.is24HourFormat(context)).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = System.currentTimeMillis() - 1000
        }.show()
    }

    fun showList(context: Context, accountId: String, conversation: String) {
        val items = forChat(context, accountId, conversation)
        if (items.isEmpty()) {
            Toast.makeText(context, R.string.pug_schedule_none, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = items.map { when_(context, it.time) + "\n" + it.text.take(80) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_schedule_list)
            .setItems(labels) { _, which ->
                val item = items[which]
                MaterialAlertDialogBuilder(context)
                    .setTitle(when_(context, item.time))
                    .setMessage(item.text)
                    .setPositiveButton(R.string.pug_schedule_send_now) { _, _ ->
                        remove(context, item.id)
                        add(context, item.copy(time = System.currentTimeMillis()))
                    }
                    .setNegativeButton(R.string.pug_schedule_delete) { _, _ -> remove(context, item.id) }
                    .setNeutralButton(android.R.string.cancel, null)
                    .show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
