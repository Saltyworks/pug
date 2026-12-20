package net.jami.games.words

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WordGameTest {
    private fun dict(code: String): WordDictionary? {
        val f = listOf("../app/src/main/assets/pugwords/$code.dawg", "app/src/main/assets/pugwords/$code.dawg").map(::File).firstOrNull { it.exists() }
        return f?.inputStream()?.use { WordDictionary.read(it) }
    }

    @Test
    fun boardIsSymmetric() {
        for (r in 0 until WordBoard.SIZE) for (c in 0 until WordBoard.SIZE) {
            val b = WordBoard.bonus(r, c)
            assertEquals(b, WordBoard.bonus(c, r))
            assertEquals(b, WordBoard.bonus(14 - r, c))
            assertEquals(b, WordBoard.bonus(r, 14 - c))
        }
        assertEquals(Bonus.START, WordBoard.bonus(7, 7))
        assertEquals(8, (0 until 225).count { WordBoard.bonus(it / 15, it % 15) == Bonus.TRIPLE_WORD })
    }

    @Test
    fun bagsHaveHundredLettersAndTwoBlanks() {
        for (l in WordLanguage.ALL) assertEquals(l.code, 100, l.counts.sum())
        val g = WordGame(WordLanguage.ENGLISH, 42, null)
        assertEquals(7, g.racks[0].size)
        assertEquals(7, g.racks[1].size)
        assertEquals(102 - 14, g.bagSize)
    }

    @Test
    fun dictionariesLoad() {
        val words = mapOf("en" to "house", "hr" to "kuća", "bs" to "hiljada", "sr" to "кућа", "ru" to "дом", "mk" to "куќа")
        for ((code, w) in words) {
            val d = dict(code) ?: continue
            val l = WordLanguage.forCode(code)!!
            assertTrue("$code $w", d.contains(l.encode(w)!!))
            assertFalse("$code ${w}qq", d.contains(l.encode(w + w)!!))
        }
    }

    /** Plays a word for whoever moves by giving them the needed tiles (tests only). */
    private fun force(g: WordGame, row: Int, col: Int, horizontal: Boolean, word: String): String {
        val seat = g.seatToMove
        val letters = g.language.encode(word)!!
        val ps = ArrayList<Placement>()
        letters.forEachIndexed { i, l ->
            val r = if (horizontal) row else row + i
            val c = if (horizontal) col + i else col
            if (g.tileAt(r, c) == null) ps.add(Placement(r, c, l, false))
        }
        g.racks[seat].clear()
        ps.forEach { g.racks[seat].add(Tile(it.letter, false)) }
        return WordGame.playText(ps)
    }

    @Test
    fun scoresAndValidates() {
        val d = dict("en")
        val g = WordGame(WordLanguage.ENGLISH, 1, d)
        // First word must cover the start square.
        val miss = force(g, 0, 0, true, "cat")
        assertFalse(g.tryMove(miss))
        val first = force(g, 7, 6, true, "cat")
        assertTrue(g.tryMove(first))
        // c=3, a=2, t=2 with (7,7)=start (no bonus) and others plain
        assertEquals(7, g.scores[0])
        // Seat 1 extends vertically through 'a' -> "bat"? use (6,7) 'b' above 'a' and (8,7) 'd'? "bad"
        val second = force(g, 6, 7, false, "bad")
        if (d != null) assertTrue(g.tryMove(second)) else assertTrue(g.tryMove(second))
        assertEquals(2, g.ply)
        assertTrue(g.scores[1] > 0)
        if (d != null) {
            val bad = force(g, 9, 7, false, "qxz")
            assertFalse(g.tryMove(bad))
        }
    }

    @Test
    fun sameSeedSameGame() {
        val a = WordGame(WordLanguage.CROATIAN, 99, null)
        val b = WordGame(WordLanguage.CROATIAN, 99, null)
        assertEquals(a.racks[0], b.racks[0])
        val swap = WordGame.swapText(a.racks[0].take(3))
        assertTrue(a.tryMove(swap)); assertTrue(b.tryMove(swap))
        assertEquals(a.racks[0], b.racks[0])
        assertTrue(a.tryMove(WordGame.PASS)); assertTrue(b.tryMove(WordGame.PASS))
        assertEquals(a.racks[1], b.racks[1])
    }

    @Test
    fun sixScorelessTurnsEndTheGame() {
        val g = WordGame(WordLanguage.RUSSIAN, 5, null)
        repeat(6) { assertTrue(g.tryMove(WordGame.PASS)) }
        assertTrue(g.finished)
        assertNotNull(g.winner())
        assertFalse(g.tryMove(WordGame.PASS))
    }
}
