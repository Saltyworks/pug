/*
 *  Pug auto-wipe.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.app.Activity
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R

/**
 * Erases Pug's accounts and chats from this phone when Pug has not been
 * opened for the chosen number of days. Off by default.
 */
object PugAutoWipe {
    private const val TAG = "PugAutoWipe"
    private const val PREFS = "pug_auto_wipe"
    private const val KEY_DAYS = "days"
    private const val KEY_LAST_OPEN = "last_open"
    private const val DAY_MS = 24L * 60 * 60 * 1000
    val choices = intArrayOf(0, 1, 3, 7, 14, 30, 60, 90)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun days(context: Context) = prefs(context).getInt(KEY_DAYS, 0)

    fun summary(context: Context): String {
        val days = days(context)
        return if (days == 0) context.getString(R.string.pug_wipe_off)
        else context.resources.getQuantityString(R.plurals.pug_wipe_on, days, days)
    }

    private fun label(context: Context, days: Int) =
        if (days == 0) context.getString(R.string.pug_wipe_never)
        else context.resources.getQuantityString(R.plurals.pug_wipe_after, days, days)

    fun showPicker(context: Context, onChanged: () -> Unit) {
        val current = choices.indexOf(days(context)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_wipe_title)
            .setSingleChoiceItems(choices.map { label(context, it) }.toTypedArray(), current) { dialog, which ->
                prefs(context).edit().putInt(KEY_DAYS, choices[which])
                    .putLong(KEY_LAST_OPEN, System.currentTimeMillis()).apply()
                schedule(context)
                dialog.dismiss()
                onChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Call from Application.onCreate(): wipes if overdue, and keeps track of when Pug is opened. */
    fun install(app: Application) {
        if (checkAndWipe(app)) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (checkAndWipe(activity)) return
                if (days(activity) > 0) {
                    prefs(activity).edit().putLong(KEY_LAST_OPEN, System.currentTimeMillis()).apply()
                    schedule(activity)
                }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** Returns true when the data was erased. */
    fun checkAndWipe(context: Context): Boolean {
        val days = days(context)
        if (days == 0) return false
        val last = prefs(context).getLong(KEY_LAST_OPEN, 0)
        if (last == 0L || System.currentTimeMillis() - last < days * DAY_MS) return false
        Log.w(TAG, "Pug was not opened for $days days: erasing accounts and chats")
        // Removes every account, conversation, file and setting, then stops the app.
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).clearApplicationUserData()
        return true
    }

    /** Wakes Pug at the deadline, so the wipe happens even if Pug is never opened again. */
    private fun schedule(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, Receiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val days = days(context)
        if (days == 0) {
            alarm.cancel(intent)
            return
        }
        val at = prefs(context).getLong(KEY_LAST_OPEN, System.currentTimeMillis()) + days * DAY_MS + 60_000
        alarm.set(AlarmManager.RTC_WAKEUP, at, intent)
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!checkAndWipe(context)) schedule(context)
        }
    }
}
