/*
 *  Pug screenshot alerts.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.WindowManager
import java.util.function.Consumer

/**
 * Tells a conversation when the person looking at it takes a screenshot
 * (Android 14 and later) or starts recording the screen (Android 15 and
 * later). Older Android versions give apps no way to know.
 */
class PugScreenCaptureWatcher(
    private val activity: Activity,
    private val onCapture: (recording: Boolean) -> Unit,
) {
    private var lastAlert = 0L
    private var screenshotCallback: Activity.ScreenCaptureCallback? = null
    private var recordingCallback: Consumer<Int>? = null

    private fun alert(recording: Boolean) {
        val now = System.currentTimeMillis()
        // Several screenshots in a row give one alert.
        if (now - lastAlert < 3000) return
        lastAlert = now
        onCapture(recording)
    }

    fun start() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && screenshotCallback == null) {
                val callback = Activity.ScreenCaptureCallback { alert(false) }
                activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
                screenshotCallback = callback
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && recordingCallback == null) {
                val callback = Consumer<Int> { state ->
                    if (state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE) alert(true)
                }
                val initial = activity.windowManager.addScreenRecordingCallback(activity.mainExecutor, callback)
                recordingCallback = callback
                if (initial == WindowManager.SCREEN_RECORDING_STATE_VISIBLE) alert(true)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Screen capture alerts are not available", e)
        }
    }

    fun stop() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                screenshotCallback?.let { activity.unregisterScreenCaptureCallback(it) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                recordingCallback?.let { activity.windowManager.removeScreenRecordingCallback(it) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to stop screen capture alerts", e)
        }
        screenshotCallback = null
        recordingCallback = null
    }

    companion object {
        private const val TAG = "PugScreenCapture"
    }
}
