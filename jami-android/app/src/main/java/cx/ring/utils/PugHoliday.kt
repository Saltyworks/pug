/*
 *  Pug holiday themes.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import java.util.Calendar

/**
 * Festive looks that turn on by themselves on the day, using the phone's own date.
 * A holiday changes the accent colour and the chat background while it lasts.
 */
object PugHoliday {
    private const val PREFS = "pug_holiday"
    private const val KEY = "mode"

    enum class Holiday { NONE, CHRISTMAS, NEW_YEAR, HALLOWEEN }

    /** What the user chose: follow the calendar, never, or always show one theme. */
    private const val AUTO = "auto"
    private const val OFF = "off"
    private const val CHRISTMAS = "christmas"
    private const val NEW_YEAR = "new_year"
    private const val HALLOWEEN = "halloween"
    private val modes = listOf(AUTO, OFF, CHRISTMAS, NEW_YEAR, HALLOWEEN)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun mode(context: Context): String =
        prefs(context).getString(KEY, AUTO)?.takeIf { it in modes } ?: AUTO

    /** The holiday on a given date. Months count from 1. */
    fun onDate(month: Int, day: Int): Holiday = when {
        // Christmas Eve to Boxing Day, and Orthodox Christmas Eve and Day
        month == 12 && day in 24..26 -> Holiday.CHRISTMAS
        month == 1 && day in 6..7 -> Holiday.CHRISTMAS
        // New Year's Eve and New Year's Day
        month == 12 && day == 31 -> Holiday.NEW_YEAR
        month == 1 && day == 1 -> Holiday.NEW_YEAR
        // The evening before Halloween and the day itself
        month == 10 && day in 30..31 -> Holiday.HALLOWEEN
        else -> Holiday.NONE
    }

    /** The holiday theme to show right now. */
    fun current(context: Context): Holiday = when (mode(context)) {
        OFF -> Holiday.NONE
        CHRISTMAS -> Holiday.CHRISTMAS
        NEW_YEAR -> Holiday.NEW_YEAR
        HALLOWEEN -> Holiday.HALLOWEEN
        else -> Calendar.getInstance().let { onDate(it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH)) }
    }

    private val launchers = mapOf(
        Holiday.NONE to "cx.ring.client.LauncherDefault",
        Holiday.CHRISTMAS to "cx.ring.client.LauncherSanta",
        Holiday.HALLOWEEN to "cx.ring.client.LauncherWitch",
        Holiday.NEW_YEAR to "cx.ring.client.LauncherNewYear",
    )

    /**
     * Shows the app icon that fits today: the pug in a Santa hat, a witch hat or a top hat on
     * holidays, the plain pug otherwise. Android only lets a running app do this, so it happens
     * when Pug is opened.
     */
    fun syncIcon(context: Context) {
        val wanted = current(context)
        val pm = context.packageManager
        try {
            // Switch the wanted icon on first, so there is never a moment without one.
            for (holiday in listOf(wanted) + launchers.keys.filter { it != wanted }) {
                val component = ComponentName(context.packageName, launchers.getValue(holiday))
                val on = holiday == wanted
                val state = pm.getComponentEnabledSetting(component)
                val isOn = when (state) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> holiday == Holiday.NONE
                    else -> false
                }
                if (isOn != on) pm.setComponentEnabledSetting(
                    component,
                    if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        } catch (e: Exception) {
            android.util.Log.w("PugHoliday", "Could not change the app icon", e)
        }
    }

    private fun label(context: Context, mode: String): String = context.getString(
        when (mode) {
            OFF -> R.string.pug_holiday_off
            CHRISTMAS -> R.string.pug_holiday_christmas
            NEW_YEAR -> R.string.pug_holiday_new_year
            HALLOWEEN -> R.string.pug_holiday_halloween
            else -> R.string.pug_holiday_auto
        }
    )

    fun currentLabel(context: Context): String = label(context, mode(context))

    /** Lets the user turn holiday themes off, or keep one on to see it now. */
    fun showPicker(activity: Activity) {
        val selected = modes.indexOf(mode(activity))
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pug_holiday_title)
            .setSingleChoiceItems(modes.map { label(activity, it) }.toTypedArray(), selected) { dialog, which ->
                dialog.dismiss()
                if (which != selected) {
                    prefs(activity).edit().putString(KEY, modes[which]).apply()
                    syncIcon(activity.applicationContext)
                    activity.recreate()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
