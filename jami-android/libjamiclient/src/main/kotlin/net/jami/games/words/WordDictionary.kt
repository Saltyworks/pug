/*
 *  Pug Words: compact word list lookup.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games.words

import java.io.DataInputStream
import java.io.InputStream

/**
 * A word list stored as a minimal word graph (see tools/pugwords/). The file is "PUGW", the
 * word count, the edge count, then one 32-bit edge each: bits 0-5 letter index, bit 6 "a word
 * ends here", bit 7 "last edge of this node", bits 8-31 index of the next node's first edge
 * (0 = none). The root's edges start at index 1.
 */
class WordDictionary private constructor(val wordCount: Int, private val edges: IntArray) {

    fun contains(word: IntArray): Boolean {
        if (word.isEmpty()) return false
        var node = 1
        var final = false
        for (letter in word) {
            if (node == 0) return false
            var i = node
            while (true) {
                if (i >= edges.size) return false
                val e = edges[i]
                if (e and 63 == letter) {
                    node = e ushr 8
                    final = e and 64 != 0
                    break
                }
                if (e and 128 != 0) return false
                i++
            }
        }
        return final
    }

    companion object {
        fun read(input: InputStream): WordDictionary {
            val data = DataInputStream(input.buffered())
            val magic = ByteArray(4)
            data.readFully(magic)
            require(String(magic, Charsets.US_ASCII) == "PUGW") { "Not a Pug Words dictionary" }
            val words = data.readInt()
            val count = data.readInt()
            val edges = IntArray(count) { data.readInt() }
            return WordDictionary(words, edges)
        }
    }
}
