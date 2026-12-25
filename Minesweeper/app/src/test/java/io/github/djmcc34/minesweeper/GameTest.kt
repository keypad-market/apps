package io.github.djmcc34.minesweeper

import io.github.djmcc34.minesweeper.Game.State
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameTest {
    /** 4x4 with mines at 0 and 15. Cell 5 is open and shows 1. */
    private fun small(cells: String = "1000020000000001") =
        Game.load("PLAYING;0;5;$cells", 4, 4, 2)!!

    @Test
    fun firstRevealAndNeighborsAreNeverMines() {
        for (start in 0 until ROWS * COLS) {
            for (seed in 0 until 20) {
                val game = Game(random = Random(seed))
                game.reveal(start)
                assertEquals(MINES, (0 until ROWS * COLS).count(game::isMine))
                assertTrue((game.neighbors(start) + start).none(game::isMine))
                assertTrue((game.neighbors(start) + start).all(game::isRevealed))
                assertTrue(game.state != State.LOST)
            }
        }
    }

    @Test
    fun neighborsStopAtEdges() {
        val game = Game()
        assertEquals(listOf(1, COLS, COLS + 1), game.neighbors(0))
        assertEquals(5, game.neighbors(COLS - 1 + COLS).size)
        assertEquals(8, game.neighbors(COLS + 1).size)
    }

    @Test
    fun cursorWrapsWithinItsRowAndColumn() {
        val game = Game.load("NEW;0;0;" + "0".repeat(ROWS * COLS))!!
        game.move(0, -1)
        assertEquals(COLS - 1, game.cursor)
        game.move(-1, 0)
        assertEquals(ROWS * COLS - 1, game.cursor)
        game.move(0, 1)
        assertEquals((ROWS - 1) * COLS, game.cursor)
        game.move(1, 0)
        assertEquals(0, game.cursor)
    }

    @Test
    fun floodFillOpensZerosAndTheirBorderOnly() {
        val game = small("1000000000000001")
        game.reveal(3)
        assertTrue(listOf(1, 2, 3, 5, 6, 7).all(game::isRevealed))
        assertFalse(game.isRevealed(0))
        assertFalse(game.isRevealed(15))
    }

    @Test
    fun flagsBlockRevealAndCount() {
        val game = small()
        game.toggleFlag(0)
        assertEquals(1, game.minesLeft)
        game.reveal(0)
        assertEquals(State.PLAYING, game.state)
        game.toggleFlag(0)
        assertEquals(2, game.minesLeft)
        game.toggleFlag(5)
        assertFalse(game.isFlagged(5))
    }

    @Test
    fun openNumberNeedsMatchingFlags() {
        val game = small()
        game.reveal(5)
        assertFalse(game.isRevealed(1))
        game.toggleFlag(0)
        game.reveal(5)
        assertTrue(game.neighbors(5).filter { it != 0 }.all(game::isRevealed))
        assertEquals(State.WON, game.state)
    }

    @Test
    fun openNumberWithWrongFlagLoses() {
        val game = small()
        game.toggleFlag(1)
        game.reveal(5)
        assertEquals(State.LOST, game.state)
    }

    @Test
    fun mineLosesAndFreezesTheGame() {
        val game = small()
        game.reveal(15)
        assertEquals(State.LOST, game.state)
        game.toggleFlag(1)
        game.reveal(2)
        game.addTime(1000)
        assertFalse(game.isFlagged(1))
        assertFalse(game.isRevealed(2))
        assertEquals(0, game.elapsedMs)
    }

    @Test
    fun openingEverySafeCellWins() {
        val game = Game(random = Random(1))
        game.reveal()
        (0 until ROWS * COLS).filterNot(game::isMine).filterNot(game::isRevealed).forEach { game.reveal(it) }
        assertEquals(State.WON, game.state)
    }

    @Test
    fun timeCountsOnlyWhilePlaying() {
        val game = Game()
        game.addTime(500)
        assertEquals(0, game.elapsedMs)
        game.reveal()
        game.addTime(500)
        assertEquals(500, game.elapsedMs)
    }

    @Test
    fun saveRoundTrips() {
        val game = Game(random = Random(3))
        game.reveal()
        game.toggleFlag((0 until ROWS * COLS).first { !game.isRevealed(it) })
        game.move(1, 1)
        game.addTime(12345)
        assertEquals(game.save(), Game.load(game.save())!!.save())
    }

    @Test
    fun invalidSavesAreRejected() {
        val cells = "0".repeat(ROWS * COLS)
        for (bad in listOf(
            "", "junk", "NEW;0;0;000", "OOPS;0;0;$cells", "NEW;-1;0;$cells", "NEW;0;999;$cells",
            "NEW;0;0;" + "9".repeat(ROWS * COLS), "PLAYING;0;0;$cells",
        )) {
            assertNull(bad, Game.load(bad))
        }
    }
}
