/*
 *  Pug in-app updater.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.BuildConfig
import cx.ring.R
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Checks the project's latest GitHub release, and when it is newer than the
 * installed build, downloads its APK and opens Android's install prompt.
 *
 * Release tags are "v1.0.<versionCode>" and carry one .apk asset, as made by
 * the release workflow. Android only installs the update when it is signed
 * with the same key as the installed app.
 */
object PugUpdater {
    private const val TAG = "PugUpdater"
    private const val PREFS = "pug_updater"
    private const val PREF_LAST_CHECK = "last_check"
    private const val PREF_SKIPPED = "skipped_version"
    private const val PREF_NOTIFIED = "notified_version"
    private const val CHECK_INTERVAL_MS = 30 * 60 * 1000L
    private const val BACKGROUND_INTERVAL_MS = 2 * 60 * 60 * 1000L
    private const val CHANNEL = "pug_updates"
    private const val NOTIFICATION_ID = 7301
    /** Set on the intent that the update notification opens. */
    const val EXTRA_SHOW_UPDATE = "pug_show_update"
    private val executor = Executors.newSingleThreadExecutor()

    private data class Release(val versionCode: Int, val name: String, val notes: String, val apkUrl: String)

    /** Checks GitHub every couple of hours while Pug isn't open and posts a notification for a new version. */
    fun install(context: Context) {
        val app = context.applicationContext
        val pending = PendingIntent.getBroadcast(app, 0, Intent(app, Receiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        app.getSystemService(AlarmManager::class.java)?.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + 10 * 60 * 1000L,
            BACKGROUND_INTERVAL_MS, pending)
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            Thread {
                try { notifyIfNewer(context.applicationContext) } finally { result.finish() }
            }.start()
        }
    }

    private fun notifyIfNewer(context: Context) {
        val release = try { fetchLatest() } catch (e: Exception) { Log.w(TAG, "Background update check failed", e); null } ?: return
        if (release.versionCode <= BuildConfig.VERSION_CODE) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt(PREF_NOTIFIED, 0) == release.versionCode) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL,
            context.getString(R.string.pug_update_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.putExtra(EXTRA_SHOW_UPDATE, true)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP) ?: return
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_ring_logo_white)
            .setContentTitle(context.getString(R.string.pug_update_available, release.name))
            .setContentText(context.getString(R.string.pug_update_tap))
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
        try {
            nm.notify(NOTIFICATION_ID, notification)
            prefs.edit().putInt(PREF_NOTIFIED, release.versionCode).apply()
        } catch (e: SecurityException) {
            Log.w(TAG, "No permission to post the update notification", e)
        }
    }

    /** Called whenever Pug comes to the front: checks every half hour and stays quiet when up to date. */
    fun checkInBackground(activity: Activity) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(PREF_LAST_CHECK, 0) < CHECK_INTERVAL_MS) return
        prefs.edit().putLong(PREF_LAST_CHECK, now).apply()
        check(activity, userRequested = false)
    }

    /** Called from the menu: always checks and reports the result. */
    fun checkNow(activity: Activity) {
        Toast.makeText(activity, R.string.pug_update_checking, Toast.LENGTH_SHORT).show()
        check(activity, userRequested = true)
    }

    private fun check(activity: Activity, userRequested: Boolean) {
        val appContext = activity.applicationContext
        executor.execute {
            val release = try {
                fetchLatest()
            } catch (e: Exception) {
                Log.w(TAG, "Update check failed", e)
                null
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val skipped = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(PREF_SKIPPED, 0)
                when {
                    release == null -> if (userRequested)
                        Toast.makeText(activity, R.string.pug_update_failed, Toast.LENGTH_LONG).show()
                    release.versionCode <= BuildConfig.VERSION_CODE -> if (userRequested)
                        Toast.makeText(activity, R.string.pug_update_none, Toast.LENGTH_SHORT).show()
                    !userRequested && release.versionCode == skipped -> Unit
                    else -> offer(activity, release)
                }
            }
        }
    }

    private fun fetchLatest(): Release? {
        val conn = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name")
            val versionCode = tag.substringAfterLast('.').toIntOrNull() ?: return null
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.optString("name").endsWith(".apk")) {
                    return Release(
                        versionCode,
                        json.optString("name").ifEmpty { tag },
                        json.optString("body"),
                        asset.getString("browser_download_url")
                    )
                }
            }
            return null
        } finally {
            conn.disconnect()
        }
    }

    private fun offer(activity: Activity, release: Release) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.pug_update_available, release.name))
            .setMessage(release.notes.ifBlank { activity.getString(R.string.pug_update_message) })
            .setPositiveButton(R.string.pug_update_install) { _, _ -> download(activity, release) }
            .setNegativeButton(R.string.pug_update_later, null)
            .setNeutralButton(R.string.pug_update_skip) { _, _ ->
                activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putInt(PREF_SKIPPED, release.versionCode).apply()
            }
            .show()
    }

    private fun download(activity: Activity, release: Release) {
        Toast.makeText(activity, R.string.pug_update_downloading, Toast.LENGTH_LONG).show()
        val appContext = activity.applicationContext
        executor.execute {
            val file = try {
                val dir = File(appContext.cacheDir, "tmp/updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "Pug-${release.versionCode}.apk")
                val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 15000
                conn.readTimeout = 60000
                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) throw IllegalStateException("HTTP ${conn.responseCode}")
                    conn.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
                } finally {
                    conn.disconnect()
                }
                out
            } catch (e: Exception) {
                Log.w(TAG, "Update download failed", e)
                null
            }
            activity.runOnUiThread {
                if (file == null) {
                    Toast.makeText(appContext, R.string.pug_update_failed, Toast.LENGTH_LONG).show()
                } else {
                    install(activity, file)
                }
            }
        }
    }

    private fun install(activity: Activity, file: File) {
        val uri = FileProvider.getUriForFile(activity, ContentUri.AUTHORITY_FILES, file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            activity.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open the installer", e)
            Toast.makeText(activity, R.string.pug_update_failed, Toast.LENGTH_LONG).show()
        }
    }
}
