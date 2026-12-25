package io.github.djmcc34.chess

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread
import kotlin.random.Random

class SearchTest {
    private fun best(level: Level, fen: String) = Search(level, Random(1)).bestMove(Position(fen))

    @Test fun everyLevelFindsMateInOne() {
        for (level in Level.entries) {
            assertEquals(parse("a1a8"), best(level, "6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1"))
            assertEquals(parse("a8a1"), best(level, "r5k1/8/8/8/8/8/5PPP/6K1 b - - 0 1"))
        }
    }

    @Test fun mediumFindsMateInTwo() =
        assertEquals(parse("a1a6"), best(Level.MEDIUM, "kbK5/pp6/1P6/8/8/8/8/R7 w - - 0 1"))

    @Test fun mediumWinsAHangingQueen() =
        assertEquals(parse("e4d5"), best(Level.MEDIUM, "4k3/8/8/3q4/4P3/8/8/4K3 w - - 0 1"))

    @Test fun capturesPastTheLimitShowADefendedPawn() {
        // Easy looks one move ahead, but must still see that c6 takes back.
        repeat(20) {
            val move = Search(Level.EASY, Random(it)).bestMove(Position("4k3/8/2p5/3p4/8/8/3Q4/4K3 w - - 0 1"))
            assertNotEquals(parse("d2d5"), move)
        }
    }

    @Test fun winningSideAvoidsStalemate() {
        val game = Game("7k/8/6K1/8/8/8/8/5Q2 w - - 0 1")
        game.play(Search(Level.MEDIUM, Random(1)).bestMove(Position("7k/8/6K1/8/8/8/8/5Q2 w - - 0 1")))
        assertEquals(Game.State.CHECKMATE, game.state)
    }

    @Test fun evaluationIsTheSameForBothColors() {
        assertEquals(0, evaluate(Position()))
        assertEquals(
            evaluate(Position("4k3/pp6/8/3n4/8/8/8/R3K3 w - - 0 1")),
            evaluate(Position("r3k3/8/8/8/3N4/8/PP6/4K3 b - - 0 1")),
        )
    }

    @Test fun hardStopsOnTimeWithALegalMove() {
        val start = System.nanoTime()
        val move = best(Level.HARD, START)
        val millis = (System.nanoTime() - start) / 1_000_000
        assertTrue("$millis ms", millis < 5000)
        assertTrue(move in Position().legalMoves())
    }

    @Test fun cancelStopsQuickly() {
        val search = Search(Level.HARD)
        val worker = thread { search.bestMove(Position()) }
        Thread.sleep(200)
        search.cancel()
        worker.join(1000)
        assertTrue(!worker.isAlive)
    }

    @Test fun mediumBeatsEasy() {
        val game = Game()
        val random = Random(7)
        while (game.state == Game.State.PLAYING) {
            val level = if (game.position.white) Level.MEDIUM else Level.EASY
            // A copy, as the app does: the search leaves its position changed.
            assertTrue(game.play(Search(level, random).bestMove(Game.load(game.save())!!.position)))
        }
        assertEquals(Game.State.CHECKMATE, game.state)
        assertTrue(!game.position.white)
    }
}
