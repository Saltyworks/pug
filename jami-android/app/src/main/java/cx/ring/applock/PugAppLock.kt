/*
 *  Pug app lock.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.applock

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import androidx.biometric.BiometricManager
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Locks Pug behind a PIN, a password or a pattern, with fingerprint or face
 * unlock as an option. The secret is never stored, only a salted PBKDF2 hash.
 *
 * The lock comes up when Pug is opened, and again when it comes back after
 * being in the background for more than a few seconds. Call screens are left
 * alone so that incoming calls can still be answered.
 */
object PugAppLock {
    enum class Type { PIN, PASSWORD, PATTERN }

    private const val PREFS = "pug_app_lock"
    private const val KEY_TYPE = "type"
    private const val KEY_HASH = "hash"
    private const val KEY_SALT = "salt"
    private const val KEY_BIOMETRIC = "biometric"
    private const val ITERATIONS = 120_000

    /** Coming back within this time does not ask again, so picking a photo does not lock. */
    private const val GRACE_MS = 5_000L

    @Volatile
    private var unlocked = false
    private var backgroundSince = 0L
    private var startedActivities = 0

    private val exempt = setOf(
        "cx.ring.client.CallActivity",
        "cx.ring.tv.call.TVCallActivity",
        PugLockActivity::class.java.name,
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context) = prefs(context).contains(KEY_HASH)

    fun type(context: Context): Type? =
        prefs(context).getString(KEY_TYPE, null)?.let { runCatching { Type.valueOf(it) }.getOrNull() }

    fun isBiometricEnabled(context: Context) = prefs(context).getBoolean(KEY_BIOMETRIC, false)

    fun setBiometricEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BIOMETRIC, enabled).apply()
    }

    fun canUseBiometric(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        ) == BiometricManager.BIOMETRIC_SUCCESS

    private fun hash(secret: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun setSecret(context: Context, type: Type, secret: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(context).edit()
            .putString(KEY_TYPE, type.name)
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_HASH, Base64.encodeToString(hash(secret, salt), Base64.NO_WRAP))
            .apply()
        unlocked = true
    }

    fun check(context: Context, secret: String): Boolean {
        val p = prefs(context)
        val salt = Base64.decode(p.getString(KEY_SALT, null) ?: return false, Base64.NO_WRAP)
        val expected = Base64.decode(p.getString(KEY_HASH, null) ?: return false, Base64.NO_WRAP)
        return MessageDigest.isEqual(expected, hash(secret, salt))
    }

    fun disable(context: Context) {
        prefs(context).edit().clear().apply()
        unlocked = true
    }

    fun onUnlocked() {
        unlocked = true
    }

    /** Watches the app's screens. Call once, from Application.onCreate(). */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (startedActivities++ == 0 && backgroundSince != 0L &&
                    SystemClock.elapsedRealtime() - backgroundSince > GRACE_MS) {
                    unlocked = false
                }
            }

            override fun onActivityResumed(activity: Activity) {
                if (unlocked || activity.javaClass.name in exempt || !isEnabled(activity)) return
                activity.startActivity(Intent(activity, PugLockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
            }

            override fun onActivityStopped(activity: Activity) {
                if (--startedActivities <= 0) {
                    startedActivities = 0
                    backgroundSince = SystemClock.elapsedRealtime()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
