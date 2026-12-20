/*
 *  Pug Words: letter sets for each language.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games.words

/**
 * One language's tiles. [letters] is the alphabet in dictionary order; [counts] and [values]
 * give how many tiles of each letter are in the bag and what each is worth. Counts and values
 * come from how often each letter appears in that language's word list. Every bag also has
 * [BLANKS] blank tiles worth 0.
 */
class WordLanguage(
    val code: String,
    val letters: String,
    val counts: IntArray,
    val values: IntArray,
) {
    init {
        require(counts.size == letters.length && values.size == letters.length) { code }
    }

    val size get() = letters.length

    fun indexOf(c: Char): Int = letters.indexOf(c.lowercaseChar())

    fun letter(i: Int): Char = letters[i]

    /** Index of every letter of [word], or null if a letter isn't in this alphabet. */
    fun encode(word: String): IntArray? {
        val out = IntArray(word.length)
        for (k in word.indices) {
            val i = indexOf(word[k])
            if (i < 0) return null
            out[k] = i
        }
        return out
    }

    fun decode(word: IntArray): String = String(CharArray(word.size) { letters[word[it]] })

    companion object {
        const val BLANKS = 2

        private fun parse(code: String, table: String): WordLanguage {
            // "a7x2 b2x5 ..." = letter, count, 'x', value
            val parts = table.trim().split(Regex("\\s+"))
            val letters = StringBuilder()
            val counts = IntArray(parts.size)
            val values = IntArray(parts.size)
            parts.forEachIndexed { i, p ->
                letters.append(p[0])
                val (c, v) = p.substring(1).split('x')
                counts[i] = c.toInt()
                values[i] = v.toInt()
            }
            return WordLanguage(code, letters.toString(), counts, values)
        }

        val ENGLISH = parse("en", "a7x2 b2x5 c4x3 d4x4 e10x1 f1x6 g3x4 h3x4 i8x1 j1x10 k1x6 l5x3 m3x4 n6x2 o6x2 p3x4 q1x10 r7x2 s9x1 t6x2 u4x4 v1x6 w1x7 x1x9 y2x5 z1x8")
        val CROATIAN = parse("hr", "a10x1 b1x6 c1x6 č2x5 ć1x8 d2x5 đ1x9 e7x2 f1x8 g2x5 h1x6 i9x1 j5x3 k4x3 l4x3 m5x3 n7x2 o8x1 p3x4 r6x2 s4x3 š1x6 t4x3 u4x3 v4x3 z2x5 ž1x8")
        val BOSNIAN = parse("bs", "a10x1 b1x6 c1x6 č2x5 ć2x5 d2x4 đ1x9 e8x2 f1x8 g2x5 h1x7 i9x1 j4x3 k3x4 l4x3 m4x3 n6x2 o8x2 p4x3 r6x2 s4x3 š2x5 t5x3 u4x3 v3x4 z2x5 ž1x7")
        val SERBIAN = parse("sr", "а10x1 б2x5 в4x3 г2x5 д3x4 ђ1x9 е7x2 ж1x7 з2x5 и9x1 ј2x5 к4x4 л3x4 љ1x7 м4x3 н6x2 њ1x6 о8x2 п4x4 р6x2 с4x3 т4x3 ћ1x6 у4x3 ф1x8 х1x7 ц1x6 ч1x6 џ1x10 ш2x5")
        val RUSSIAN = parse("ru", "а8x1 б2x5 в6x2 г2x5 д2x4 е7x1 ж1x6 з2x4 и7x1 й1x5 к3x3 л4x3 м4x3 н5x2 о8x1 п3x3 р5x2 с5x2 т4x3 у3x3 ф1x8 х1x5 ц1x7 ч1x5 ш3x4 щ1x5 ъ1x10 ы2x4 ь1x5 э1x10 ю2x4 я3x4")
        val MACEDONIAN = parse("mk", "а11x1 б1x6 в6x3 г1x6 д3x4 ѓ1x10 е8x2 ж1x8 з2x5 ѕ1x10 и8x2 ј1x6 к3x4 л4x4 љ1x10 м2x5 н7x2 њ1x7 о8x2 п4x4 р6x3 с4x3 т6x3 ќ1x10 у3x4 ф1x8 х1x10 ц1x7 ч1x6 џ1x10 ш1x6")

        val ALL = listOf(ENGLISH, CROATIAN, SERBIAN, RUSSIAN, BOSNIAN, MACEDONIAN)

        fun forCode(code: String): WordLanguage? = ALL.firstOrNull { it.code == code }
    }
}
