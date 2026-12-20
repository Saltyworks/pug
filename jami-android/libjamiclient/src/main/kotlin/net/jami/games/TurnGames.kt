/*
 *  Pug turn-based games over chat messages.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package net.jami.games

import java.security.SecureRandom

/**
 * Turn-based games (chess, and any later game) are played with normal chat messages, so a
 * move reaches the other player over the chat's encrypted peer-to-peer channel even when
 * they are offline: it waits in the conversation until both phones sync, minutes or days later.
 *
 * Each game message is readable text followed by invisible characters that carry one event:
 *
 *     pg1|<kind>|<game id>|<type>|<ply>|<arg>|<nonce>
 *
 * Types shared by every game: inv (invite, arg = game options), acc (accept or join, arg =
 * the joiner's part of the setup, such as half a shuffle seed), dec (decline), cx (cancel an
 * invite), st (start a group game before every seat is taken), mv (move, arg = the game's own
 * move text), rs (resign or leave), do / da / dd (offer, accept or decline a draw, two players
 * only). The ply is the number of moves already played when the event was sent, so every
 * phone puts events in the same order.
 */
object GameWire {
    private const val MARK_START = '\u2062'
    private const val MARK_END = '\u2061'
    private const val ZERO = '\u200B'
    private const val ONE = '\u200C'
    private const val VERSION = "pg1"

    const val INVITE = "inv"
    const val ACCEPT = "acc"
    const val DECLINE = "dec"
    const val CANCEL = "cx"
    const val START = "st"
    const val MOVE = "mv"
    const val RESIGN = "rs"
    const val DRAW_OFFER = "do"
    const val DRAW_ACCEPT = "da"
    const val DRAW_DECLINE = "dd"

    private val random = SecureRandom()
    private const val ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"

    fun newId(length: Int = 10): String = buildString { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    data class Payload(val kind: String, val gameId: String, val type: String, val ply: Int, val arg: String, val nonce: String) {
        fun encode(): String = "$VERSION|$kind|$gameId|$type|$ply|$arg|$nonce"
    }

    private fun hidden(text: String): String = MARK_START + text.toByteArray(Charsets.UTF_8).joinToString("") { b ->
        (0 until 8).map { bit -> if ((b.toInt() shr (7 - bit)) and 1 == 1) ONE else ZERO }.joinToString("")
    } + MARK_END

    /** The full message body: the readable text, then the hidden event. */
    fun body(visible: String, payload: Payload): String =
        visible.filter { it != MARK_START && it != MARK_END } + hidden(payload.encode())

    /** The readable part of a game message. */
    fun visibleText(body: String): String {
        val s = body.lastIndexOf(MARK_START)
        return if (s >= 0) body.substring(0, s) else body
    }

    fun isGameMessage(body: String?): Boolean = parse(body) != null

    fun parse(body: String?): Payload? {
        if (body == null || !body.endsWith(MARK_END)) return null
        val s = body.lastIndexOf(MARK_START)
        if (s < 0) return null
        val bits = body.substring(s + 1, body.length - 1)
        if (bits.isEmpty() || bits.length % 8 != 0 || bits.length > 8 * 512 || bits.any { it != ZERO && it != ONE }) return null
        val text = String(ByteArray(bits.length / 8) { i ->
            bits.substring(i * 8, i * 8 + 8).fold(0) { acc, c -> acc * 2 + if (c == ONE) 1 else 0 }.toByte()
        }, Charsets.UTF_8)
        val parts = text.split('|')
        if (parts.size != 7 || parts[0] != VERSION) return null
        val ply = parts[4].toIntOrNull() ?: return null
        if (parts[1].isEmpty() || parts[2].isEmpty() || parts[6].isEmpty()) return null
        return Payload(parts[1], parts[2], parts[3], ply, parts[5], parts[6])
    }
}

/** One game event as seen on this phone. [author] is the sender's Jami URI. */
data class GameEvent(
    val kind: String,
    val gameId: String,
    val type: String,
    val ply: Int,
    val arg: String,
    val nonce: String,
    val fromMe: Boolean,
    val timestamp: Long,
    val author: String = "",
)

/** A player in a game, in the order they joined; the inviter is first. */
data class GamePlayer(val uri: String, val isMe: Boolean, val joinArg: String)

/** What a game is set up from: the invite's options and the players who joined. */
data class GameSetup(val inviteArg: String, val players: List<GamePlayer>)

/** The rules of one game, as needed to replay it. */
interface GameRules {
    /** How many players the game takes, for these invite options. */
    fun playerCount(inviteArg: String): IntRange = 2..2
    /** True if this member may take a seat, for example when the invite names who is invited. */
    fun canJoin(inviteArg: String, uri: String): Boolean = true
    /** The engine for a game that has started. */
    fun engineFor(setup: GameSetup): TurnEngine?
}

/**
 * A game's moves. Players are numbered by their place in [GameSetup.players]:
 * 0 is the inviter, then the others in the order they joined.
 */
interface TurnEngine {
    /** The player whose turn it is. */
    val seatToMove: Int
    val ply: Int
    /** Plays a move if it is legal for the player to move. */
    fun tryMove(arg: String): Boolean
    /** A natural end such as checkmate: the winner (null for a draw), a reason and, for some games, the placings. */
    fun naturalEnd(): NaturalEnd?
    /**
     * A player left a game of three or more. Returns false if the game can't go on without them;
     * then it ends. Games for two never call this: the other player wins.
     */
    fun removePlayer(seat: Int): Boolean = false

    data class NaturalEnd(val winnerSeat: Int?, val reason: String, val placing: List<Int> = emptyList())
}

/** The state of one game, rebuilt from its events in the same way on every phone. */
class GameSession private constructor(
    val kind: String,
    val gameId: String,
    val inviteArg: String,
    val inviterIsMe: Boolean,
) {
    enum class Status { INVITED, ACTIVE, DECLINED, CANCELLED, FINISHED }
    enum class Result { NONE, I_WON, THEY_WON, DRAW }

    var status = Status.INVITED
        private set
    var result = Result.NONE
        private set
    /** Why the game ended: checkmate, stalemate, resign, draw_agreed and so on. */
    var endReason: String? = null
        private set
    /** The winner's place in [players], or null. */
    var winnerSeat: Int? = null
        private set
    /** Players from first to last place, if the game ranks them. */
    var placing: List<Int> = emptyList()
        private set
    /** True when the draw offer on the table is mine; false when it is theirs; null if none. */
    var drawOfferedByMe: Boolean? = null
        private set
    var lastActivity = 0L
        private set
    var startedAt = 0L
        private set
    /** Players seated so far, inviter first. */
    var players: List<GamePlayer> = emptyList()
        private set
    /** Players who left the game. */
    var left: Set<Int> = emptySet()
        private set
    /** How many players the game takes. */
    var playerCount: IntRange = 2..2
        private set
    /** My place in [players], or -1 if I don't play. */
    val mySeat: Int get() = players.indexOfFirst { it.isMe }
    /** The engine; only set once the game has started. */
    var engineOrNull: TurnEngine? = null
        private set
    val engine: TurnEngine get() = engineOrNull!!
    val ply: Int get() = engineOrNull?.ply ?: 0
    val seatToMove: Int get() = engineOrNull?.seatToMove ?: -1

    val isMyTurn: Boolean get() = status == Status.ACTIVE && mySeat >= 0 && seatToMove == mySeat
    val isOver: Boolean get() = status == Status.DECLINED || status == Status.CANCELLED || status == Status.FINISHED
    /** An invite I haven't answered, with a seat still free for me. */
    val waitingForMyAnswer: Boolean get() = status == Status.INVITED && mySeat < 0 && canIJoin
    private var canIJoin = false

    companion object {
        fun replay(events: Collection<GameEvent>, rules: GameRules, myUri: String? = null): GameSession? {
            val ordered = events.distinctBy { it.nonce }.sortedWith(compareBy({ it.timestamp }, { it.nonce }))
            val invite = ordered.firstOrNull { it.type == GameWire.INVITE } ?: return null
            val s = GameSession(invite.kind, invite.gameId, invite.arg, invite.fromMe)
            s.startedAt = invite.timestamp
            s.lastActivity = ordered.maxOf { it.timestamp }
            val count = rules.playerCount(invite.arg)
            s.playerCount = count
            // Who sent an event: the author's URI, or for older events "me" / "peer".
            fun who(e: GameEvent) = e.author.ifEmpty { if (e.fromMe) "me" else "peer" }
            val inviter = who(invite)
            val seated = arrayListOf(GamePlayer(inviter, invite.fromMe, ""))
            var start: GameEvent? = null
            var closed: Status? = null
            for (e in ordered) {
                if (start != null || closed != null) break
                val author = who(e)
                when (e.type) {
                    GameWire.CANCEL -> if (author == inviter) closed = Status.CANCELLED
                    GameWire.DECLINE -> if (author != inviter && count.last == 2 && seated.size == 1) closed = Status.DECLINED
                    GameWire.ACCEPT, GameWire.MOVE -> if (author != inviter && seated.none { it.uri == author } &&
                        rules.canJoin(invite.arg, author)) {
                        seated.add(GamePlayer(author, e.fromMe, if (e.type == GameWire.ACCEPT) e.arg else ""))
                        if (seated.size >= count.last) start = e
                    }
                    GameWire.START -> if (author == inviter && seated.size >= count.first) start = e
                }
            }
            s.players = seated
            val iAmIn = seated.any { it.isMe }
            s.canIJoin = !iAmIn && seated.size < count.last && (myUri == null || rules.canJoin(invite.arg, myUri))
            if (closed != null) { s.status = closed; return s }
            if (start == null) { s.status = Status.INVITED; return s }
            val engine = rules.engineFor(GameSetup(invite.arg, seated)) ?: return null
            s.engineOrNull = engine
            s.status = Status.ACTIVE
            val seatOf = HashMap<String, Int>().apply { seated.forEachIndexed { i, p -> put(p.uri, i) } }
            val two = seated.size == 2
            val left = HashSet<Int>()

            val byPly = ordered.filter { it.type != GameWire.INVITE }.groupBy { it.ply }
            while (true) {
                val here = byPly[engine.ply].orEmpty()
                // Leaving or agreeing a draw at this ply comes before any move at this ply.
                var offerBy: Int? = null
                for (e in here) {
                    val seat = seatOf[who(e)] ?: continue
                    if (seat in left) continue
                    when (e.type) {
                        GameWire.RESIGN -> {
                            left.add(seat)
                            val remaining = seated.indices.filter { it !in left }
                            if (two || remaining.size < 2 || !engine.removePlayer(seat)) {
                                s.left = left
                                val winner = remaining.singleOrNull()
                                s.finish(winner, "resign", emptyList())
                                return s
                            }
                        }
                        GameWire.DRAW_OFFER -> if (two && offerBy == null) offerBy = seat
                        GameWire.DRAW_DECLINE -> if (offerBy != null && offerBy != seat) offerBy = null
                        GameWire.DRAW_ACCEPT -> if (offerBy != null && offerBy != seat) {
                            s.finish(null, "draw_agreed", emptyList())
                            return s
                        }
                    }
                }
                s.left = left
                engine.naturalEnd()?.let { end ->
                    s.finish(end.winnerSeat, end.reason, end.placing)
                    return s
                }
                val toMove = engine.seatToMove
                val moved = here.filter { it.type == GameWire.MOVE && seatOf[who(it)] == toMove }.any { engine.tryMove(it.arg) }
                if (!moved) {
                    s.drawOfferedByMe = offerBy?.let { it == s.mySeat }
                    return s
                }
            }
        }
    }

    private fun finish(winner: Int?, reason: String, placing: List<Int>) {
        status = Status.FINISHED
        winnerSeat = winner
        this.placing = placing
        result = when {
            winner == null -> Result.DRAW
            winner == mySeat -> Result.I_WON
            else -> Result.THEY_WON
        }
        endReason = reason
        drawOfferedByMe = null
    }
}

/** Chess as a turn game. Invite options: "w" or "b" for the inviter's colour. */
class ChessEngine(private val inviterWhite: Boolean = true) : TurnEngine {
    val game = Chess.Game()
    /** The player (0 = inviter, 1 = the other) who has white. */
    val whitePlayer: Int get() = if (inviterWhite) 0 else 1
    override val seatToMove: Int get() = if (game.position.whiteToMove) whitePlayer else 1 - whitePlayer
    override val ply: Int get() = game.ply

    override fun tryMove(arg: String): Boolean {
        val move = Chess.Move.fromUci(arg) ?: return false
        return game.play(move) != null
    }

    override fun naturalEnd(): TurnEngine.NaturalEnd? = when (game.outcome) {
        Chess.Outcome.ONGOING -> null
        // After checkmate, the side to move has lost.
        Chess.Outcome.CHECKMATE -> TurnEngine.NaturalEnd(1 - seatToMove, "checkmate")
        Chess.Outcome.STALEMATE -> TurnEngine.NaturalEnd(null, "stalemate")
        Chess.Outcome.INSUFFICIENT -> TurnEngine.NaturalEnd(null, "insufficient")
        Chess.Outcome.REPETITION -> TurnEngine.NaturalEnd(null, "repetition")
        Chess.Outcome.FIFTY_MOVES -> TurnEngine.NaturalEnd(null, "fifty_moves")
    }

    /** True if this player has white. */
    fun isWhite(seat: Int) = seat == whitePlayer

    companion object : GameRules {
        const val KIND = "chess"
        override fun engineFor(setup: GameSetup): TurnEngine = ChessEngine(setup.inviteArg != "b")
    }
}
