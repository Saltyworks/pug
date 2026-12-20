/*
 *  Pug voice changer settings.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.utils

import android.content.Context
import android.system.Os
import android.util.Log
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import cx.ring.R
import java.io.File

/**
 * Lets the user pick a voice for calls and voice messages. The voice is
 * changed on the phone, by the calling engine, which reads the chosen name
 * from a small file whose path it finds in PUG_VOICE_EFFECT_FILE.
 */
object PugVoiceChanger {
    private const val TAG = "PugVoiceChanger"
    private const val FILE_NAME = "voice_effect"

    /** The names the calling engine knows, in the order shown to the user. */
    private val voices = listOf(
        "off" to R.string.pug_voice_off,
        "bass" to R.string.pug_voice_bass,
        "cartoon" to R.string.pug_voice_cartoon,
        "helium" to R.string.pug_voice_helium,
        "villain" to R.string.pug_voice_villain,
        "robot" to R.string.pug_voice_robot,
        "alien" to R.string.pug_voice_alien,
        "cave" to R.string.pug_voice_cave,
        "radio" to R.string.pug_voice_radio,
        "monster" to R.string.pug_voice_monster,
        "oldman" to R.string.pug_voice_oldman,
        "oldwoman" to R.string.pug_voice_oldwoman,
        "darkmask" to R.string.pug_voice_darkmask,
    )

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    /** Must run before the calling engine starts. */
    fun init(context: Context) {
        try {
            Os.setenv("PUG_VOICE_EFFECT_FILE", file(context).absolutePath, true)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to set up the voice changer", e)
        }
    }

    fun current(context: Context): String =
        try {
            file(context).takeIf { it.exists() }?.readText()?.trim()
                ?.takeIf { name -> voices.any { it.first == name } } ?: "off"
        } catch (e: Exception) {
            "off"
        }

    fun set(context: Context, name: String) {
        try {
            file(context).writeText(name)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to save the voice", e)
        }
    }

    /** Shows the list of voices. The choice applies to calls and voice messages at once. */
    fun currentLabel(context: Context): String {
        val name = current(context)
        return context.getString(voices.first { it.first == name }.second)
    }

    fun showPicker(context: Context, onChanged: () -> Unit = {}) {
        val selected = voices.indexOfFirst { it.first == current(context) }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.pug_voice_title)
            .setSingleChoiceItems(voices.map { context.getString(it.second) }.toTypedArray(), selected) { dialog, which ->
                set(context, voices[which].first)
                Toast.makeText(context, context.getString(R.string.pug_voice_set, context.getString(voices[which].second)), Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                onChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
