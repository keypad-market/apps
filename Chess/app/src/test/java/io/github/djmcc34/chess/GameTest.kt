package io.github.djmcc34.chess

import io.github.djmcc34.chess.Game.State
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val KIWIPETE = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"

fun square(name: String) = (8 - name[1].digitToInt()) * 8 + (name[0] - 'a')

/** "e2e4", or "e7e8q" to promote. */
fun parse(move: String) = moveOf(
    square(move.take(2)), square(move.substring(2, 4)),
    move.getOrNull(4)?.let { " pnbrq".indexOf(it) } ?: 0,
)

fun Game.playAll(moves: String) = moves.split(" ").forEach { assertTrue(it, play(parse(it))) }

class GameTest {
    private fun perft(position: Position, depth: Int): Long {
        if (depth == 0) return 1
        val moves = IntArray(MAX_MOVES)
        var nodes = 0L
        for (i in 0 until position.generate(moves)) {
            position.make(moves[i])
            if (!position.illegal()) nodes += perft(position, depth - 1)
            position.unmake()
        }
        return nodes
    }

    private fun checkPerft(fen: String, vararg expected: Long) =
        expected.forEachIndexed { i, n -> assertEquals("depth ${i + 1}", n, perft(Position(fen), i + 1)) }

    @Test fun perftStart() = checkPerft(START, 20, 400, 8902, 197281, 4865609)
    @Test fun perftKiwipete() = checkPerft(KIWIPETE, 48, 2039, 97862, 4085603)
    @Test fun perftEnPassantPins() =
        checkPerft("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 14, 191, 2812, 43238, 674624)
    @Test fun perftPromotions() = checkPerft(
        "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 6, 264, 9467, 422333,
    )
    @Test fun perftPromotionChecks() =
        checkPerft("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 44, 1486, 62379, 2103487)
    @Test fun perftMiddlegame() = checkPerft(
        "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10", 46, 2079, 89890, 3894594,
    )

    @Test fun unmakeRestoresEverything() {
        val position = Position(KIWIPETE)
        val before = position.board.clone()
        val moves = position.legalMoves()
        for (move in moves) {
            position.make(move)
            position.unmake()
            assertArrayEquals(before, position.board)
            assertEquals(moves, position.legalMoves())
        }
    }

    @Test fun foolsMateIsCheckmate() {
        val game = Game()
        game.playAll("f2f3 e7e5 g2g4 d8h4")
        assertEquals(State.CHECKMATE, game.state)
        assertTrue(game.position.white)
        assertFalse(game.play(parse("a2a3")))
        game.undo()
        assertEquals(State.PLAYING, game.state)
    }

    @Test fun stalemate() {
        val game = Game("7k/8/6K1/8/8/8/8/5Q2 w - - 0 1")
        game.playAll("f1f7")
        assertEquals(State.STALEMATE, game.state)
    }

    @Test fun castlingMovesTheRook() {
        val game = Game("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        game.playAll("e1g1 e8c8")
        assertEquals(ROOK, game.position.board[square("f1")])
        assertEquals(-ROOK, game.position.board[square("d8")])
        assertEquals(0, game.position.board[square("h1")])
        assertEquals(0, game.position.board[square("a8")])
    }

    @Test fun noCastlingThroughAttackOrAfterMoving() {
        assertFalse(Game("4kr2/8/8/8/8/8/8/R3K2R w KQ - 0 1").play(parse("e1g1")))
        val game = Game("4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1")
        game.playAll("h1h2 e8e7 h2h1 e7e8")
        assertFalse(game.play(parse("e1g1")))
        assertTrue(game.play(parse("e1c1")))
    }

    @Test fun enPassantOnlyImmediately() {
        val game = Game()
        game.playAll("e2e4 a7a6 e4e5 d7d5")
        assertTrue(game.play(parse("e5d6")))
        assertEquals(0, game.position.board[square("d5")])
        game.undo()
        assertEquals(-PAWN, game.position.board[square("d5")])
        game.playAll("h2h3 h7h6")
        assertFalse(game.play(parse("e5d6")))
    }

    @Test fun promotionNeedsAPiece() {
        val game = Game("7k/P7/8/8/8/8/8/K7 w - - 0 1")
        assertFalse(game.play(parse("a7a8")))
        game.playAll("a7a8n")
        assertEquals(KNIGHT, game.position.board[0])
        assertEquals(State.INSUFFICIENT, game.state)
        game.undo()
        assertEquals(PAWN, game.position.board[square("a7")])
    }

    @Test fun threefoldRepetition() {
        val game = Game()
        val dance = "g1f3 g8f6 f3g1 f6g8"
        game.playAll(dance)
        game.playAll("g1f3 g8f6 f3g1")
        assertEquals(State.PLAYING, game.state)
        game.playAll("f6g8")
        assertEquals(State.REPETITION, game.state)
    }

    @Test fun lostCastlingRightsAreADifferentPosition() {
        val game = Game("4k3/p7/8/8/8/8/8/4K2R w K - 0 1")
        game.playAll("h1g1 e8d8 g1h1 d8e8 h1g1 e8d8 g1h1 d8e8")
        assertEquals(State.PLAYING, game.state)
        // This position first occurred after the first rook move, so now it is the third time.
        game.playAll("h1g1")
        assertEquals(State.REPETITION, game.state)
    }

    @Test fun enPassantCountsForRepetitionOnlyWhenLegal() {
        // The first e4 leaves a legal capture on d4, so that position is not the later ones.
        val real = Game("4k3/8/8/8/3p4/8/4P3/4K3 w - - 0 1")
        real.playAll("e2e4 e8d8 e1d1 d8e8 d1e1 e8d8 e1d1 d8e8 d1e1")
        assertEquals(State.PLAYING, real.state)
        // No pawn can capture here, so every occurrence counts.
        val none = Game("4k3/8/8/8/p7/8/4P3/4K3 w - - 0 1")
        none.playAll("e2e4 e8d8 e1d1 d8e8 d1e1 e8d8 e1d1 d8e8 d1e1")
        assertEquals(State.REPETITION, none.state)
    }

    @Test fun fiftyMoveRuleButMateWins() {
        val game = Game("7k/8/8/8/8/8/8/K6R b - - 99 80")
        game.playAll("h8g8")
        assertEquals(State.FIFTY_MOVES, game.state)
        val mate = Game("7k/8/6K1/8/8/8/8/R7 w - - 99 80")
        mate.playAll("a1a8")
        assertEquals(State.CHECKMATE, mate.state)
    }

    @Test fun insufficientMaterial() {
        fun state(board: String) = Game("$board w - - 0 1").state
        assertEquals(State.INSUFFICIENT, state("k7/8/8/8/8/8/8/K7"))
        assertEquals(State.INSUFFICIENT, state("k7/8/8/8/8/8/8/K6N"))
        assertEquals(State.INSUFFICIENT, state("k7/8/8/8/8/8/8/K6B"))
        assertEquals(State.INSUFFICIENT, state("k1b5/8/8/8/8/8/8/K6B"))
        assertEquals(State.PLAYING, state("kb6/8/8/8/8/8/8/K6B"))
        assertEquals(State.PLAYING, state("k7/8/8/8/8/8/8/K5NN"))
        assertEquals(State.PLAYING, state("k7/7p/8/8/8/8/8/K7"))
    }

    @Test fun saveRoundTripKeepsHistory() {
        val game = Game()
        game.playAll("g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1")
        val loaded = Game.load(game.save())!!
        assertArrayEquals(game.position.board, loaded.position.board)
        loaded.playAll("f6g8")
        assertEquals(State.REPETITION, loaded.state)
        assertNotNull(Game.load(""))
        assertNull(Game.load("junk"))
        assertNull(Game.load(parse("e2e5").toString()))
    }

    @Test fun historyGrowsPastItsFirstBuffer() {
        val position = Position()
        repeat(150) { "g1f3 g8f6 f3g1 f6g8".split(" ").forEach { m -> position.make(parse(m)) } }
        repeat(600) { position.unmake() }
        assertArrayEquals(Position().board, position.board)
    }
}
