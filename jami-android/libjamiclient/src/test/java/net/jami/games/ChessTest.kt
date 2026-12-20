/*
 *  Pug chess rules tests.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessTest {
    private fun perft(fen: String, depth: Int) = Chess.perft(Chess.Position.fromFen(fen)!!, depth)

    @Test
    fun perftStart() {
        assertEquals(20L, perft(Chess.START_FEN, 1))
        assertEquals(400L, perft(Chess.START_FEN, 2))
        assertEquals(8902L, perft(Chess.START_FEN, 3))
        assertEquals(197281L, perft(Chess.START_FEN, 4))
    }

    @Test
    fun perftKiwipete() {
        val fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"
        assertEquals(48L, perft(fen, 1))
        assertEquals(2039L, perft(fen, 2))
        assertEquals(97862L, perft(fen, 3))
    }

    @Test
    fun perftEndgame() {
        assertEquals(43238L, perft("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 4))
    }

    @Test
    fun perftPromotions() {
        assertEquals(9467L, perft("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 3))
        assertEquals(62379L, perft("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 3))
    }

    @Test
    fun foolsMate() {
        val g = Chess.Game()
        for (m in listOf("f2f3", "e7e5", "g2g4", "d8h4")) assertNotNull(g.play(Chess.Move.fromUci(m)!!))
        assertEquals(Chess.Outcome.CHECKMATE, g.outcome)
        assertEquals("Qh4#", g.sans.last())
    }

    @Test
    fun illegalMoveRejected() {
        val g = Chess.Game()
        assertNull(g.play(Chess.Move.fromUci("e2e5")!!))
        assertNull(g.play(Chess.Move.fromUci("e7e5")!!))
    }

    @Test
    fun stalemate() {
        val g = Chess.Game(Chess.Position.fromFen("7k/8/6Q1/8/8/8/8/K7 w - - 0 1")!!)
        assertNotNull(g.play(Chess.Move.fromUci("g6f7")!!))
        assertEquals(Chess.Outcome.STALEMATE, g.outcome)
    }

    @Test
    fun castlingAndSan() {
        val p = Chess.Position.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")!!
        assertEquals("O-O", p.san(Chess.Move.fromUci("e1g1")!!))
        assertEquals("O-O-O", p.san(Chess.Move.fromUci("e1c1")!!))
        val after = p.play(Chess.Move.fromUci("e1g1")!!)
        assertEquals('R', after[5])
        assertEquals('K', after[6])
    }

    @Test
    fun enPassant() {
        val p = Chess.Position.fromFen("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1")!!
        val m = p.findLegal(Chess.Move.fromUci("e5d6")!!)!!
        assertTrue(p.isEnPassant(m))
        assertEquals("exd6", p.san(m))
        assertEquals(Chess.EMPTY, p.play(m)[Chess.parseSquare("d5")])
    }

    @Test
    fun promotion() {
        val p = Chess.Position.fromFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1")!!
        val m = p.findLegal(Chess.Move.fromUci("a7a8n")!!)!!
        assertEquals("a8=N", p.san(m))
        assertEquals('N', p.play(m)[56])
    }

    @Test
    fun insufficientMaterial() {
        assertTrue(Chess.Position.fromFen("4k3/8/8/8/8/8/8/4KB2 w - - 0 1")!!.insufficientMaterial())
        assertFalse(Chess.Position.fromFen("4k3/8/8/8/8/8/8/4KR2 w - - 0 1")!!.insufficientMaterial())
    }

    @Test
    fun repetition() {
        val g = Chess.Game()
        val loop = listOf("g1f3", "g8f6", "f3g1", "f6g8")
        repeat(2) { for (m in loop) g.play(Chess.Move.fromUci(m)!!) }
        assertEquals(Chess.Outcome.REPETITION, g.outcome)
    }

    @Test
    fun wireRoundTrip() {
        val p = GameWire.Payload("chess", "abc", GameWire.MOVE, 3, "e7e8q", "n1")
        val body = GameWire.body("♟ e8=Q", p)
        assertEquals(p, GameWire.parse(body))
        assertEquals("♟ e8=Q", GameWire.visibleText(body))
        assertNull(GameWire.parse("hello"))
    }

    private var t = 0L
    private fun ev(type: String, ply: Int, fromMe: Boolean, arg: String = "") =
        GameEvent("chess", "g", type, ply, arg, GameWire.newId(), fromMe, ++t, if (fromMe) "jami:me" else "jami:peer")

    private fun session(events: List<GameEvent>) = GameSession.replay(events, ChessEngine)!!

    @Test
    fun sessionFlow() {
        val events = mutableListOf(ev(GameWire.INVITE, 0, true, "w"))
        assertEquals(GameSession.Status.INVITED, session(events).status)
        events += ev(GameWire.ACCEPT, 0, false)
        assertTrue(session(events).isMyTurn)
        events += ev(GameWire.MOVE, 0, true, "f2f3")
        events += ev(GameWire.MOVE, 1, false, "e7e5")
        // An illegal or out-of-turn move is ignored.
        events += ev(GameWire.MOVE, 2, false, "d7d5")
        events += ev(GameWire.MOVE, 2, true, "g2g4")
        events += ev(GameWire.MOVE, 3, false, "d8h4")
        val s = session(events)
        assertEquals(GameSession.Status.FINISHED, s.status)
        assertEquals(GameSession.Result.THEY_WON, s.result)
        assertEquals("checkmate", s.endReason)
        // The same events seen from the other phone give the mirror result.
        val mirrored = session(events.map { it.copy(fromMe = !it.fromMe) })
        assertEquals(1, mirrored.mySeat)
        assertEquals(GameSession.Result.I_WON, mirrored.result)
    }

    @Test
    fun resignAndDraw() {
        val base = listOf(ev(GameWire.INVITE, 0, false, "w"), ev(GameWire.ACCEPT, 0, true), ev(GameWire.MOVE, 0, false, "e2e4"))
        val resigned = session(base + ev(GameWire.RESIGN, 1, true))
        assertEquals(GameSession.Result.THEY_WON, resigned.result)
        val offered = session(base + ev(GameWire.DRAW_OFFER, 1, false))
        assertEquals(false, offered.drawOfferedByMe)
        val drawn = session(base + ev(GameWire.DRAW_OFFER, 1, false) + ev(GameWire.DRAW_ACCEPT, 1, true))
        assertEquals(GameSession.Result.DRAW, drawn.result)
        val declined = session(base + ev(GameWire.DECLINE, 0, true))
        assertEquals(GameSession.Status.ACTIVE, declined.status)
        val refused = session(listOf(ev(GameWire.INVITE, 0, false, "b"), ev(GameWire.DECLINE, 0, true)))
        assertEquals(GameSession.Status.DECLINED, refused.status)
    }

    @Test
    fun inviterPlaysBlack() {
        val events = listOf(ev(GameWire.INVITE, 0, true, "b"), ev(GameWire.ACCEPT, 0, false))
        val s = session(events)
        assertFalse(s.isMyTurn)
        val after = session(events + ev(GameWire.MOVE, 0, false, "e2e4"))
        assertTrue(after.isMyTurn)
        // A move from the wrong player is ignored.
        val wrong = session(events + ev(GameWire.MOVE, 0, true, "e2e4"))
        assertEquals(0, wrong.ply)
    }

    private class Race(val players: Int) : TurnEngine {
        var turn = 0
        val out = HashSet<Int>()
        override val seatToMove get() = turn
        override var ply = 0
        override fun tryMove(arg: String): Boolean {
            ply++
            do { turn = (turn + 1) % players } while (turn in out)
            return true
        }
        override fun naturalEnd() = if (ply >= 9) TurnEngine.NaturalEnd(turn, "finish") else null
        override fun removePlayer(seat: Int): Boolean { out.add(seat); if (turn == seat) tryMove("skip").also { ply-- }; return true }
    }

    @Test
    fun groupGame() {
        val rules = object : GameRules {
            override fun playerCount(inviteArg: String) = 2..4
            override fun engineFor(setup: GameSetup): TurnEngine = Race(setup.players.size)
        }
        fun e(type: String, who: String, ply: Int = 0) =
            GameEvent("race", "g", type, ply, "", GameWire.newId(), who == "a", ++t, "jami:$who")
        val evs = mutableListOf(e(GameWire.INVITE, "a"), e(GameWire.ACCEPT, "b"))
        assertEquals(GameSession.Status.INVITED, GameSession.replay(evs, rules)!!.status)
        evs += e(GameWire.ACCEPT, "c")
        evs += e(GameWire.ACCEPT, "c")
        evs += e(GameWire.START, "a")
        val s = GameSession.replay(evs, rules)!!
        assertEquals(GameSession.Status.ACTIVE, s.status)
        assertEquals(3, s.players.size)
        assertTrue(s.isMyTurn)
        evs += e(GameWire.MOVE, "a", 0)
        evs += e(GameWire.RESIGN, "b", 1)
        val after = GameSession.replay(evs, rules)!!
        assertEquals(GameSession.Status.ACTIVE, after.status)
        assertEquals(setOf(1), after.left)
        assertEquals(2, after.seatToMove)
    }
}
