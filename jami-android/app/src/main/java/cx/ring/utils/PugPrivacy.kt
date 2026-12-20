/*
 *  Pug privacy settings.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import net.jami.model.ConfigKey
import net.jami.services.AccountService

object PugPrivacy {
    private const val PREFS = "pug_privacy"
    private const val KEY_HIDE_NOTIFICATION_TEXT = "hide_notification_text"
    private const val KEY_PRIVATE_KEYBOARD = "private_keyboard"
    private const val KEY_SHOW_ONLINE = "show_online"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Notifications say only "New message", without who or what. On by default. */
    fun hideNotificationText(context: Context) = prefs(context).getBoolean(KEY_HIDE_NOTIFICATION_TEXT, true)
    fun setHideNotificationText(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean(KEY_HIDE_NOTIFICATION_TEXT, on).apply()

    /** Asks the keyboard not to learn from or remember what is typed in Pug. On by default. */
    fun privateKeyboard(context: Context) = prefs(context).getBoolean(KEY_PRIVATE_KEYBOARD, true)
    fun setPrivateKeyboard(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean(KEY_PRIVATE_KEYBOARD, on).apply()

    /**
     * Shows others when you are online. Turning it off also stops you seeing
     * when they are, because your phone no longer shares or asks for it.
     */
    fun showOnline(context: Context) = prefs(context).getBoolean(KEY_SHOW_ONLINE, true)
    fun setShowOnline(context: Context, accountService: AccountService, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_ONLINE, on).apply()
        applyOnline(context, accountService)
    }

    fun applyOnline(context: Context, accountService: AccountService) {
        val on = showOnline(context)
        for (account in accountService.observableAccountList.blockingFirst()) {
            if (!account.isJami) continue
            if (account.details[ConfigKey.PRESENCE_ENABLE.key]?.toBoolean() == on) continue
            account.setDetail(ConfigKey.PRESENCE_ENABLE, on)
            accountService.setAccountDetails(account.accountId, account.details)
        }
    }

    /** Keeps every text field in the app on the private keyboard setting. */
    fun install(app: android.app.Application) {
        app.registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) {
                val decor = activity.window?.decorView ?: return
                decor.viewTreeObserver.addOnGlobalLayoutListener { applyKeyboard(decor) }
            }
            override fun onActivityStarted(activity: android.app.Activity) {}
            override fun onActivityResumed(activity: android.app.Activity) {}
            override fun onActivityPaused(activity: android.app.Activity) {}
            override fun onActivityStopped(activity: android.app.Activity) {}
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: android.app.Activity) {}
        })
    }

    /** Applies the private keyboard to every text field under [root]. */
    fun applyKeyboard(root: View) {
        if (!privateKeyboard(root.context)) return
        fun walk(v: View) {
            if (v is EditText && v.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0)
                v.imeOptions = v.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
    }
}
