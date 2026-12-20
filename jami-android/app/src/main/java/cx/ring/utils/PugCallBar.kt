/*
 *  Pug call bar: a small bar at the top of the screen while a call goes on outside Pug.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Chronometer
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R

object PugCallBar {
    private const val TAG = "PugCallBar"
    private const val PREFS = "pug_call_bar"
    private const val KEY_ASKED = "asked_overlay"
    private const val KEY_WANTED = "wanted_overlay"

    private var bar: View? = null
    private var callStart = 0L

    /** Called every second by the call screen with the call's length in seconds. */
    fun setDuration(seconds: Long) {
        if (seconds > 0) callStart = SystemClock.elapsedRealtime() - seconds * 1000
    }

    fun reset() {
        callStart = 0L
    }

    /** Remembers that a call was left without the bar, so the permission can be offered later. */
    fun noteLeftCall(context: Context) {
        if (Settings.canDrawOverlays(context)) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_WANTED, true).apply()
    }

    /**
     * Asks once for permission to show the bar over other apps. Never during a call screen:
     * leaving the call for the system settings would cut its camera and microphone.
     */
    fun askPermissionOnce(activity: Activity) {
        if (Settings.canDrawOverlays(activity)) return
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_WANTED, false) || prefs.getBoolean(KEY_ASKED, false)) return
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.pug_call_bar_title)
            .setMessage(R.string.pug_call_bar_message)
            .setPositiveButton(R.string.pug_call_bar_allow) { _, _ ->
                try {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + activity.packageName)))
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to open the overlay setting", e)
                }
            }
            .setNegativeButton(R.string.pug_update_later, null)
            .show()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(activity: Activity) {
        if (bar != null || !Settings.canDrawOverlays(activity)) return
        val app = activity.applicationContext
        val taskId = activity.taskId
        val density = app.resources.displayMetrics.density
        val pad = (14 * density).toInt()
        val view = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
            background = GradientDrawable().apply {
                cornerRadius = 20 * density
                setColor(0xFF1F9D55.toInt())
            }
            addView(TextView(app).apply {
                text = app.getString(R.string.pug_call_bar_text)
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 14f
            })
            addView(Chronometer(app).apply {
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 14f
                setPadding(pad / 2, 0, 0, 0)
                base = if (callStart > 0) callStart else SystemClock.elapsedRealtime()
                start()
            })
            setOnClickListener {
                // Take the bar away at once, so the tap feels instant.
                hide(app)
                try {
                    app.getSystemService(ActivityManager::class.java)?.moveTaskToFront(
                        taskId, ActivityManager.MOVE_TASK_NO_USER_ACTION)
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to return to the call", e)
                }
            }
        }
        val statusBar = app.resources.getIdentifier("status_bar_height", "dimen", "android")
            .let { if (it > 0) app.resources.getDimensionPixelSize(it) else (24 * density).toInt() }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBar + (4 * density).toInt()
        }
        try {
            app.getSystemService(WindowManager::class.java).addView(view, params)
            bar = view
        } catch (e: Exception) {
            Log.w(TAG, "Unable to show the call bar", e)
        }
    }

    fun hide(context: Context) {
        val view = bar ?: return
        bar = null
        try {
            context.applicationContext.getSystemService(WindowManager::class.java).removeView(view)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to hide the call bar", e)
        }
    }
}
