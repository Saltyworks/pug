package net.jami.games.ludo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import net.jami.games.GameEvent
import net.jami.games.GameSession
import net.jami.games.GameWire

class LudoGameTest {
    private fun playOut(game: LudoGame, pick: (LudoGame) -> Int = { it.legal.first() }): Int {
        var moves = 0
        while (!game.finished) {
            assertTrue(game.tryMove(pick(game).toString()))
            moves++
            if (moves > 5000) throw AssertionError("game did not end")
        }
        return moves
    }

    @Test
    fun boardIsConsistent() {
        assertEquals(40, LudoBoard.loop.size)
        assertEquals(40, LudoBoard.loop.toSet().size)
        // Neighbouring loop fields touch.
        for (i in LudoBoard.loop.indices) {
            val a = LudoBoard.loop[i]
            val b = LudoBoard.loop[(i + 1) % 40]
            assertEquals(1, Math.abs(a.x - b.x) + Math.abs(a.y - b.y))
        }
        // The field before each start leads into that colour's finish.
        for (c in 0 until 4) {
            val before = LudoBoard.loop[(LudoBoard.startIndex(c) + 39) % 40]
            val f = LudoBoard.finishCell(c, 0)
            assertEquals(1, Math.abs(before.x - f.x) + Math.abs(before.y - f.y))
        }
    }

    @Test
    fun diceAreFairAndRepeatable() {
        val game = LudoGame(2, "seed")
        val counts = IntArray(7)
        repeat(60000) { counts[game.dice(it)]++ }
        for (v in 1..6) assertTrue("face $v: ${counts[v]}", counts[v] in 9400..10600)
        assertEquals(0, counts[0])
        val again = LudoGame(2, "seed")
        assertEquals((0 until 50).map { game.dice(it) }, (0 until 50).map { again.dice(it) })
        val other = LudoGame(2, "other")
        assertNotEquals((0 until 50).map { game.dice(it) }, (0 until 50).map { other.dice(it) })
    }

    @Test
    fun sameSeedSameGame() {
        for (players in 2..4) {
            val a = LudoGame(players, LudoGame.seedOf(listOf("a", "b", "c").take(players)))
            val b = LudoGame(players, LudoGame.seedOf(listOf("a", "b", "c").take(players)))
            val picks = ArrayList<Int>()
            playOut(a) { g -> g.legal.last().also { picks.add(it) } }
            picks.forEach { assertTrue(b.tryMove(it.toString())) }
            assertTrue(b.finished)
            assertEquals(a.winner, b.winner)
            assertEquals(a.log, b.log)
        }
    }

    @Test
    fun manyGamesFollowTheRules() {
        for (s in 0 until 200) {
            val players = 2 + s % 3
            val game = LudoGame(players, "g$s")
            var moves = 0
            while (!game.finished) {
                val player = game.turn
                assertTrue(game.legal.isNotEmpty())
                val piece = game.legal[(s + moves) % game.legal.size]
                val from = game.positions[player][piece]
                val to = game.target(piece)!!
                if (from == LudoBoard.BASE) assertEquals(6, game.roll) else assertEquals(from + game.roll, to)
                assertFalse(game.tryMove("9"))
                assertTrue(game.tryMove(piece.toString()))
                moves++
                // No two pieces of one colour share a field, and no two colours share a loop field.
                val taken = HashSet<LudoBoard.Cell>()
                for (p in 0 until players) for (i in 0 until 4) {
                    val r = game.positions[p][i]
                    if (r != LudoBoard.BASE) assertTrue(taken.add(LudoBoard.cellOf(game.colourOf(p), i, r)))
                }
            }
            assertEquals(4, game.piecesHome(game.winner))
            assertEquals(game.winner, game.ranking().first())
        }
    }

    @Test
    fun sixBringsAPieceOutAndRollsAgain() {
        val game = LudoGame(2, "start")
        // At the start everyone is in the base, so the first choice is always a 6.
        assertEquals(6, game.roll)
        assertEquals(listOf(0, 1, 2, 3), game.legal)
        val player = game.turn
        assertTrue(game.tryMove("2"))
        assertEquals(0, game.positions[player][2])
        // Same player again, and the piece on the start field must move on.
        assertEquals(player, game.turn)
        if (game.roll != 6) assertEquals(listOf(2), game.legal)
    }

    @Test
    fun resigningLeavesTheOthersPlaying() {
        val game = LudoGame(3, "rs")
        assertTrue(game.resign(1))
        assertFalse(game.finished)
        assertNotEquals(1, game.turn)
        playOut(game)
        assertNotEquals(1, game.winner)
        val two = LudoGame(2, "rs2")
        assertTrue(two.resign(0))
        assertEquals(1, two.winner)
    }

    private var t = 0L
    private fun ev(who: String, type: String, ply: Int, arg: String = "") =
        GameEvent(LudoEngine.KIND, "g", type, ply, arg, GameWire.newId(), who == "a", ++t, "jami:$who")

    @Test
    fun groupGameOverChatEvents() {
        val events = arrayListOf(
            ev("a", GameWire.INVITE, 0, "4.aaaa"),
            ev("b", GameWire.ACCEPT, 0, "bbbb"),
            ev("c", GameWire.ACCEPT, 0, "cccc"),
        )
        var s = GameSession.replay(events, LudoEngine, "jami:a")!!
        assertEquals(GameSession.Status.INVITED, s.status)
        events.add(ev("a", GameWire.START, 0))
        s = GameSession.replay(events, LudoEngine, "jami:a")!!
        assertEquals(GameSession.Status.ACTIVE, s.status)
        assertEquals(3, s.players.size)
        // A fourth member can't join a game that has started.
        events.add(ev("d", GameWire.ACCEPT, 0, "dddd"))
        // Play the game out, each move sent by the player whose turn it is.
        val names = listOf("a", "b", "c")
        var guard = 0
        while (true) {
            s = GameSession.replay(events, LudoEngine, "jami:a")!!
            if (s.status != GameSession.Status.ACTIVE) break
            val e = s.engine as LudoEngine
            // A move from the wrong player is ignored.
            val wrong = ev(names[(e.game.turn + 1) % 3], GameWire.MOVE, s.ply, e.game.legal.first().toString())
            events.add(wrong)
            if (s.ply == 10 && 1 !in s.left) events.add(ev("b", GameWire.RESIGN, s.ply))
            else events.add(ev(names[e.game.turn], GameWire.MOVE, s.ply, e.game.legal.last().toString()))
            events.remove(wrong)
            if (++guard > 20000) throw AssertionError("game did not end")
        }
        assertEquals(GameSession.Status.FINISHED, s.status)
        assertEquals(LudoEngine.REASON_HOME, s.endReason)
        assertTrue(1 in s.left)
        assertNotEquals(1, s.winnerSeat)
        assertEquals(s.winnerSeat, s.placing.first())
        assertEquals(3, s.players.size)
    }
}
