/*
 *  Pug message translation.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Hands a message's text to a translator app on the phone (Google Translate or any other).
 * Nothing is bundled and nothing is sent by Pug itself.
 */
object PugTranslate {
    private const val ACTION_TRANSLATE = "android.intent.action.TRANSLATE"

    private fun translateIntent(text: String) = Intent(ACTION_TRANSLATE)
        .putExtra(Intent.EXTRA_TEXT, text)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun processTextIntent(text: String) = Intent(Intent.ACTION_PROCESS_TEXT)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun canHandle(context: Context, intent: Intent): Boolean =
        context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()

    /** Activities that offer translation through the text-selection menu. */
    private fun translatorProcessText(context: Context, text: String): Intent? {
        val intent = processTextIntent(text)
        val match = context.packageManager.queryIntentActivities(intent, 0).firstOrNull { info ->
            val label = info.loadLabel(context.packageManager).toString().lowercase()
            label.contains("translat") || label.contains("prevedi") || label.contains("перев")
                || info.activityInfo.packageName.contains("translat")
        } ?: return null
        return intent.setClassName(match.activityInfo.packageName, match.activityInfo.name)
    }

    fun isAvailable(context: Context): Boolean =
        canHandle(context, translateIntent("")) || translatorProcessText(context, "") != null

    fun translate(context: Context, text: String): Boolean {
        val intents = listOfNotNull(
            translateIntent(text).takeIf { canHandle(context, it) },
            translatorProcessText(context, text)
        )
        for (intent in intents) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return false
    }
}
