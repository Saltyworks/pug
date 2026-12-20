/*
 *  Pug in-app language picker.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R

object PugLanguage {
    /** Language tag to its name, written in that language. An empty tag follows the phone. */
    private val languages = listOf(
        "en" to "English",
        "hr" to "Hrvatski",
        "sr" to "Српски",
        "ru" to "Русский",
        "bs" to "Bosanski",
        "mk" to "Македонски",
    )

    private fun currentTag(): String =
        AppCompatDelegate.getApplicationLocales().takeIf { !it.isEmpty }?.get(0)?.language ?: ""

    fun currentLabel(context: Context): String {
        val tag = currentTag()
        return languages.firstOrNull { it.first == tag }?.second ?: context.getString(R.string.pug_language_system)
    }

    fun showPicker(context: Context, onChanged: () -> Unit) {
        val tags = listOf("") + languages.map { it.first }
        val labels = (listOf(context.getString(R.string.pug_language_system)) + languages.map { it.second }).toTypedArray()
        val selected = tags.indexOf(currentTag()).coerceAtLeast(0)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_language_title)
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                dialog.dismiss()
                val tag = tags[which]
                AppCompatDelegate.setApplicationLocales(
                    if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
                onChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
