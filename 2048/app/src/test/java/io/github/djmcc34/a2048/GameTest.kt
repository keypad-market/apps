package io.github.djmcc34.a2048

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GameTest {
    private val stuck = "2,4,2,4,4,2,4,2,2,4,2,4,4,2,4,2"

    private fun game(tiles: String, score: Int = 0, record: Int = 0) =
        Game.load("$tiles;$score;$record;false;;0", Random(1))!!

    private fun row(tiles: String) = game("$tiles,0,0,0,0,0,0,0,0,0,0,0,0")

    /** The board as the slide left it, without the new tile. */
    private fun Game.settled() = board.clone().also { it[spawned] = 0 }

    private fun checkRow(before: String, direction: Direction, after: String, gained: Int) {
        val game = row(before)
        assertTrue(game.move(direction))
        assertEquals(before, after, game.settled().take(4).joinToString(","))
        assertEquals(before, gained, game.score)
    }

    @Test
    fun mergesOncePerMove() {
        checkRow("2,2,2,2", Direction.LEFT, "4,4,0,0", 8)
        checkRow("2,2,2,2", Direction.RIGHT, "0,0,4,4", 8)
        checkRow("2,2,4,0", Direction.LEFT, "4,4,0,0", 4)
        checkRow("4,2,2,0", Direction.LEFT, "4,4,0,0", 4)
        checkRow("8,4,2,2", Direction.LEFT, "8,4,4,0", 4)
    }

    @Test
    fun mergesNearestTheWallFirst() {
        checkRow("2,2,2,0", Direction.LEFT, "4,2,0,0", 4)
        checkRow("2,2,2,0", Direction.RIGHT, "0,0,2,4", 4)
    }

    @Test
    fun slidesAcrossGapsButNotThroughTiles() {
        checkRow("2,0,0,2", Direction.LEFT, "4,0,0,0", 4)
        checkRow("0,0,0,2", Direction.LEFT, "2,0,0,0", 0)
        checkRow("2,0,4,2", Direction.LEFT, "2,4,2,0", 0)
    }

    @Test
    fun movesColumns() {
        val tiles = "2,0,0,0,2,0,0,0,4,0,0,0,0,0,0,0"
        val up = game(tiles).apply { move(Direction.UP) }.settled()
        assertEquals(listOf(4, 4, 0, 0), listOf(up[0], up[4], up[8], up[12]))
        val down = game(tiles).apply { move(Direction.DOWN) }.settled()
        assertEquals(listOf(0, 0, 4, 4), listOf(down[0], down[4], down[8], down[12]))
    }

    @Test
    fun unchangedBoardAddsNoTile() {
        val game = row("2,4,0,0")
        val before = game.save()
        assertFalse(game.move(Direction.LEFT))
        assertEquals(before, game.save())
    }

    @Test
    fun spawnsOneTileTenPercentFours() {
        var fours = 0
        val random = Random(7)
        repeat(5000) {
            val game = Game.load("0,0,0,2,0,0,0,0,0,0,0,0,0,0,0,0;0;0;false;;0", random)!!
            game.move(Direction.LEFT)
            assertEquals(2, game.board.count { it != 0 })
            if (game.board[game.spawned] == 4) fours++
        }
        assertTrue("$fours fours", fours in 400..600)
    }

    @Test
    fun winWaitsForAnswerThenContinues() {
        val game = row("1024,1024,0,0")
        game.move(Direction.LEFT)
        assertTrue(game.won)
        assertFalse(game.move(Direction.RIGHT))
        assertTrue(Game.load(game.save())!!.won)
        game.keepGoing()
        assertFalse(game.won)
        assertTrue(game.move(Direction.RIGHT))
        assertFalse(Game.load(game.save())!!.won)
    }

    @Test
    fun undoingTheWinningMoveLetsItBeWonAgain() {
        val game = row("1024,1024,0,0")
        game.move(Direction.LEFT)
        game.keepGoing()
        game.undo()
        game.move(Direction.LEFT)
        assertTrue(game.won)
    }

    @Test
    fun overOnlyWhenNothingCanMove() {
        assertTrue(game(stuck).over)
        assertFalse(game(stuck.replaceFirst("2", "0")).over)
        assertFalse(game(stuck.replaceFirst("2", "4")).over) // full, but two 4s can merge
    }

    @Test
    fun undoTakesBackOneMoveAndItsRecord() {
        val game = game("2,2,0,0,0,0,0,0,0,0,0,0,0,0,0,0", score = 100, record = 102)
        val before = game.board.toList()
        game.move(Direction.LEFT)
        assertEquals(104, game.best)
        val loaded = Game.load(game.save())!!
        assertTrue(loaded.undo())
        assertEquals(before, loaded.board.toList())
        assertEquals(100, loaded.score)
        assertEquals(102, loaded.best)
        assertFalse(loaded.undo())
    }

    @Test
    fun newGameIsNotInProgressUntilAMove() {
        val game = Game(random = Random(3))
        assertEquals(2, game.board.count { it != 0 })
        assertFalse(game.inProgress)
        while (!Direction.entries.any { game.move(it) }) Unit
        assertTrue(game.inProgress)
    }

    @Test
    fun rejectsBadSaves() {
        assertNotNull(Game.load(Game().save()))
        assertNull(Game.load(""))
        assertNull(Game.load("2,3;0;0;false;;0"))
        assertNull(Game.load(stuck.replaceFirst("2", "3") + ";0;0;false;;0"))
    }
}
