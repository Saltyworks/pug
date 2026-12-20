/*
 *  Pug accent colours.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R

/** The accent colour the user picked in Settings. The choice is kept on this phone. */
object PugAccent {
    private const val PREFS = "pug_accent"
    private const val KEY = "accent"

    private class Preset(val id: String, val label: Int, val overlay: Int, val color: Int, val bubble: Int)

    private val presets = listOf(
        Preset("amber", R.string.pug_accent_amber, R.style.ThemeOverlay_Pug_Accent_Amber, R.color.accent_amber, R.color.bubble_amber),
        Preset("red", R.string.pug_accent_red, R.style.ThemeOverlay_Pug_Accent_Red, R.color.accent_red, R.color.bubble_red),
        Preset("rose", R.string.pug_accent_rose, R.style.ThemeOverlay_Pug_Accent_Rose, R.color.accent_rose, R.color.bubble_rose),
        Preset("violet", R.string.pug_accent_violet, R.style.ThemeOverlay_Pug_Accent_Violet, R.color.accent_violet, R.color.bubble_violet),
        Preset("blue", R.string.pug_accent_blue, R.style.ThemeOverlay_Pug_Accent_Blue, R.color.accent_blue, R.color.bubble_blue),
        Preset("teal", R.string.pug_accent_teal, R.style.ThemeOverlay_Pug_Accent_Teal, R.color.accent_teal, R.color.bubble_teal),
        Preset("green", R.string.pug_accent_green, R.style.ThemeOverlay_Pug_Accent_Green, R.color.accent_green, R.color.bubble_green),
        Preset("slate", R.string.pug_accent_slate, R.style.ThemeOverlay_Pug_Accent_Slate, R.color.accent_slate, R.color.bubble_slate),
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun current(context: Context): Preset {
        val id = prefs(context).getString(KEY, null)
        return presets.firstOrNull { it.id == id } ?: presets[0]
    }

    fun currentLabel(context: Context): String = context.getString(current(context).label)

    /** The default colour of outgoing bubbles for the chosen accent. */
    @ColorInt
    fun bubbleColor(context: Context): Int = context.getColor(
        when (PugHoliday.current(context)) {
            PugHoliday.Holiday.CHRISTMAS -> R.color.bubble_christmas
            PugHoliday.Holiday.NEW_YEAR -> R.color.bubble_new_year
            PugHoliday.Holiday.HALLOWEEN -> R.color.bubble_halloween
            PugHoliday.Holiday.NONE -> current(context).bubble
        }
    )

    /** The overlay to lay over a screen: the holiday's while one lasts, else the chosen accent. */
    private fun overlay(context: Context): Int = when (PugHoliday.current(context)) {
        PugHoliday.Holiday.CHRISTMAS -> R.style.ThemeOverlay_Pug_Accent_Christmas
        PugHoliday.Holiday.NEW_YEAR -> R.style.ThemeOverlay_Pug_Accent_NewYear
        PugHoliday.Holiday.HALLOWEEN -> R.style.ThemeOverlay_Pug_Accent_Halloween
        PugHoliday.Holiday.NONE -> current(context).overlay
    }

    /** Reads an accent attribute such as R.attr.pugAccent from the screen's theme. */
    @ColorInt
    fun color(context: Context, @AttrRes attr: Int): Int {
        val value = TypedValue()
        return if (context.theme.resolveAttribute(attr, value, true)) {
            if (value.resourceId != 0) context.getColor(value.resourceId) else value.data
        } else context.getColor(current(context).color)
    }

    /** Lays the chosen accent over the theme of every screen before it is drawn. */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                activity.theme.applyStyle(overlay(activity), true)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                // Before Android 10 there is no earlier callback.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
                    activity.theme.applyStyle(overlay(activity), true)
            }

            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** Lets the user pick an accent, then redraws the screen with it. */
    fun showPicker(activity: Activity) {
        val labels = presets.map { preset ->
            val text = "\u25CF  " + activity.getString(preset.label)
            SpannableString(text).apply {
                setSpan(ForegroundColorSpan(activity.getColor(preset.color)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }.toTypedArray<CharSequence>()
        val selected = presets.indexOf(current(activity))
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pug_accent_title)
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                dialog.dismiss()
                if (which != selected) {
                    prefs(activity).edit().putString(KEY, presets[which].id).apply()
                    activity.recreate()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
