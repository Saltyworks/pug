/*
 *  Pug account backups.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.backup

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import cx.ring.application.JamiApplication
import cx.ring.utils.AndroidFileUtils
import net.jami.model.Account
import net.jami.services.AccountService
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Backups are Jami account archives (contacts, chats list, keys), encrypted with the account
 * password when it has one. They are written to a folder the user picks once, which can be a
 * cloud folder (Google Drive, Proton Drive and others sync it on their own). No server is used.
 */
object PugBackup {
    private const val TAG = "PugBackup"
    private const val PREFS = "pug_backup"
    private const val KEY_FOLDER = "folder"
    private const val KEY_AUTO_DAYS = "auto_days"
    private const val KEY_LAST = "last"
    private const val KEY_HISTORY = "history"
    private const val KEY_SECRET = "secret"
    private const val KEY_NUDGED = "nudged"
    private const val KEY_FIRST_SEEN = "first_seen"
    private const val KEYSTORE_ALIAS = "pug_backup_secret"
    const val FILE_PREFIX = "Pug-backup-"
    const val KEEP = 5
    private const val DAY_MS = 24L * 60 * 60 * 1000

    data class Entry(val time: Long, val name: String, val size: Long, val uri: String, val location: String)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun folder(context: Context): Uri? = prefs(context).getString(KEY_FOLDER, null)?.let { Uri.parse(it) }
    fun setFolder(context: Context, uri: Uri) {
        context.contentResolver.takePersistableUriPermission(uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        prefs(context).edit().putString(KEY_FOLDER, uri.toString()).apply()
    }

    fun folderLabel(context: Context): String? {
        val uri = folder(context) ?: return null
        val doc = DocumentFile.fromTreeUri(context, uri)
        val app = try {
            context.packageManager.resolveContentProvider(uri.authority ?: "", 0)
                ?.loadLabel(context.packageManager)?.toString()
        } catch (e: Exception) { null }
        return listOfNotNull(app, doc?.name).joinToString(" · ").ifEmpty { null }
    }

    fun autoDays(context: Context) = prefs(context).getInt(KEY_AUTO_DAYS, 0)
    fun setAutoDays(context: Context, days: Int) {
        prefs(context).edit().putInt(KEY_AUTO_DAYS, days).apply()
        schedule(context)
    }

    fun lastBackup(context: Context): Long = prefs(context).getLong(KEY_LAST, 0)

    fun history(context: Context): List<Entry> {
        val arr = try { JSONArray(prefs(context).getString(KEY_HISTORY, "[]")) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { Entry(it.optLong("time"), it.optString("name"), it.optLong("size"), it.optString("uri"), it.optString("location")) }
        }.sortedByDescending { it.time }
    }

    private fun saveHistory(context: Context, list: List<Entry>) {
        val arr = JSONArray()
        list.sortedByDescending { it.time }.take(30).forEach {
            arr.put(JSONObject().put("time", it.time).put("name", it.name).put("size", it.size).put("uri", it.uri).put("location", it.location))
        }
        prefs(context).edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun removeFromHistory(context: Context, entry: Entry) = saveHistory(context, history(context).filter { it.uri != entry.uri })

    // ---- stored account secret, for automatic backups ----

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(KEYSTORE_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return gen.generateKey()
    }

    fun storeSecret(context: Context, accountId: String, scheme: String, password: String) {
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, keystoreKey()) }
            val data = cipher.doFinal("$accountId\n$scheme\n$password".toByteArray())
            val blob = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
            prefs(context).edit().putString(KEY_SECRET, blob).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Unable to keep the backup secret", e)
        }
    }

    private fun loadSecret(context: Context): Triple<String, String, String>? = try {
        val blob = prefs(context).getString(KEY_SECRET, null) ?: return null
        val (iv, data) = blob.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, iv))
        }
        val parts = String(cipher.doFinal(data)).split("\n", limit = 3)
        Triple(parts[0], parts[1], parts.getOrElse(2) { "" })
    } catch (e: Exception) {
        Log.w(TAG, "Unable to read the backup secret", e); null
    }

    fun hasSecret(context: Context) = prefs(context).contains(KEY_SECRET)

    // ---- making a backup ----

    private fun fileName(account: Account): String {
        val name = (account.registeredName.ifEmpty { account.displayUsername ?: "account" })
            .replace(Regex("[^A-Za-z0-9._-]"), "_").take(32)
        return FILE_PREFIX + name + "-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date()) + ".gz"
    }

    /** Exports the account and writes it to the backup folder. Runs on a background thread. */
    fun runBackup(context: Context, accountService: AccountService, account: Account, scheme: String, password: String): Entry {
        val tree = folder(context) ?: error("No backup folder")
        val dir = DocumentFile.fromTreeUri(context, tree) ?: error("Backup folder is not available")
        val cacheDir = File(AndroidFileUtils.getTempShareDir(context), "pug-backup").apply { mkdirs() }
        val tmp = File(cacheDir, "archive.gz").apply { delete() }
        try {
            accountService.exportToFile(account.accountId, tmp.absolutePath, scheme, password).blockingAwait()
            val name = fileName(account)
            val doc = dir.createFile("application/gzip", name) ?: error("Unable to create the backup file")
            context.contentResolver.openOutputStream(doc.uri, "w")!!.use { out -> tmp.inputStream().use { it.copyTo(out) } }
            val entry = Entry(System.currentTimeMillis(), doc.name ?: name, tmp.length(), doc.uri.toString(), folderLabel(context) ?: "")
            saveHistory(context, history(context) + entry)
            prefs(context).edit().putLong(KEY_LAST, entry.time).apply()
            prune(context, dir)
            return entry
        } finally {
            tmp.delete()
        }
    }

    /** Keeps the newest [KEEP] Pug backups in the folder. */
    private fun prune(context: Context, dir: DocumentFile) {
        val files = dir.listFiles().filter { it.name?.startsWith(FILE_PREFIX) == true }.sortedByDescending { it.lastModified() }
        val removed = files.drop(KEEP)
        removed.forEach { it.delete() }
        if (removed.isNotEmpty()) {
            val gone = removed.map { it.uri.toString() }.toSet()
            saveHistory(context, history(context).filter { it.uri !in gone })
        }
    }

    // ---- automatic backups ----

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(context, 7, Intent(context, AutoReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val days = autoDays(context)
        if (days <= 0 || folder(context) == null) { am.cancel(pi); return }
        val interval = days * DAY_MS
        val next = (lastBackup(context).takeIf { it > 0 } ?: System.currentTimeMillis()) + interval
        am.setInexactRepeating(AlarmManager.RTC, maxOf(next, System.currentTimeMillis() + 60_000), interval, pi)
    }

    class AutoReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            Thread {
                try { autoBackup(context.applicationContext) } finally { result.finish() }
            }.start()
        }
    }

    private fun autoBackup(context: Context) {
        val days = autoDays(context)
        if (days <= 0 || folder(context) == null) return
        if (System.currentTimeMillis() - lastBackup(context) < days * DAY_MS - DAY_MS / 2) return
        val (accountId, scheme, password) = loadSecret(context) ?: return
        val service = JamiApplication.instance?.mAccountService ?: return
        try {
            val account = service.observableAccountList
                .map { list -> list.firstOrNull { it.accountId == accountId } ?: throw NoSuchElementException() }
                .retryWhen { it.delay(5, TimeUnit.SECONDS) }
                .timeout(90, TimeUnit.SECONDS)
                .blockingFirst()
            runBackup(context, service, account, scheme, password)
        } catch (e: Exception) {
            Log.w(TAG, "Automatic backup failed", e)
        }
    }

    // ---- reminder ----

    /** True when the user should be reminded to back up. Records the reminder. */
    fun shouldNudge(context: Context): Boolean {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        if (!p.contains(KEY_FIRST_SEEN)) p.edit().putLong(KEY_FIRST_SEEN, now).apply()
        val last = lastBackup(context)
        val nudged = p.getLong(KEY_NUDGED, 0)
        val due = when {
            last == 0L -> nudged == 0L || now - nudged > 7 * DAY_MS
            autoDays(context) > 0 -> now - last > (autoDays(context) * 3L) * DAY_MS && now - nudged > 7 * DAY_MS
            else -> now - last > 30 * DAY_MS && now - nudged > 7 * DAY_MS
        }
        if (due) p.edit().putLong(KEY_NUDGED, now).apply()
        return due
    }
}
