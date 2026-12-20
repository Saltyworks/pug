/*
 *  Pug Words: loads the word lists shipped in the app.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.words

import android.content.Context
import android.util.Log
import net.jami.games.words.WordDictionary
import net.jami.games.words.WordLanguage

/** The word lists live in assets/pugwords/<language>.dawg; each is read once and kept. */
object PugWordsDictionaries {
    private const val TAG = "PugWordsDictionaries"
    private val loaded = HashMap<String, WordDictionary>()

    /** Reads a word list. Call it off the main thread; it takes a moment the first time. */
    fun get(context: Context, language: WordLanguage): WordDictionary? = synchronized(loaded) {
        loaded[language.code]?.let { return it }
        try {
            context.applicationContext.assets.open("pugwords/${language.code}.dawg").use { WordDictionary.read(it) }
                .also { loaded[language.code] = it }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read the ${language.code} word list", e)
            null
        }
    }

    /** The word list if it is already read; otherwise starts reading it in the background and returns null. */
    fun getIfLoaded(context: Context, language: WordLanguage): WordDictionary? {
        synchronized(loaded) { loaded[language.code]?.let { return it } }
        val app = context.applicationContext
        Thread { get(app, language) }.start()
        return null
    }

    /** The language of the app, if Pug Words has a word list for it, else English. */
    fun defaultLanguage(context: Context): WordLanguage {
        val code = context.resources.configuration.locales[0].language
        return WordLanguage.forCode(code) ?: WordLanguage.ENGLISH
    }

    fun languageName(context: Context, language: WordLanguage): String = context.getString(when (language.code) {
        "hr" -> cx.ring.R.string.pugwords_lang_hr
        "sr" -> cx.ring.R.string.pugwords_lang_sr
        "ru" -> cx.ring.R.string.pugwords_lang_ru
        "bs" -> cx.ring.R.string.pugwords_lang_bs
        "mk" -> cx.ring.R.string.pugwords_lang_mk
        else -> cx.ring.R.string.pugwords_lang_en
    })
}
