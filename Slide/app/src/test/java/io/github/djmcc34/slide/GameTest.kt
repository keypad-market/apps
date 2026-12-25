package io.github.djmcc34.slide

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GameTest {
    private fun board(vararg tiles: Int) = tiles

    @Test fun solvabilityMatchesEveryReachable3x3Board() {
        val start = board(1, 2, 3, 4, 5, 6, 7, 8, 0).toList()
        val seen = hashSetOf(start)
        val queue = ArrayDeque(seen)
        while (queue.isNotEmpty()) {
            val tiles = queue.removeFirst()
            assertTrue(Game.solvable(3, tiles.toIntArray()))
            val gap = tiles.indexOf(0)
            for ((dr, dc) in listOf(0 to 1, 1 to 0, 0 to -1, -1 to 0)) {
                val r = gap / 3 + dr
                val c = gap % 3 + dc
                if (r !in 0..2 || c !in 0..2) continue
                val next = tiles.toMutableList()
                next[gap] = next[r * 3 + c]
                next[r * 3 + c] = 0
                if (seen.add(next)) queue += next
            }
        }
        assertEquals(181440, seen.size) // half of 9!, so every other board is unsolvable
        assertFalse(Game.solvable(3, board(2, 1, 3, 4, 5, 6, 7, 8, 0)))
    }

    @Test fun knownEvenBoards() {
        val solved = IntArray(16) { (it + 1) % 16 }
        assertTrue(Game.solvable(4, solved))
        solved[13] = 15
        solved[14] = 14
        assertFalse(Game.solvable(4, solved)) // the famous 14-15 swap
    }

    @Test fun movesKeepBoardsSolvable() {
        for (size in Game.SIZES) {
            val game = Game.new(size, Random(size))
            val random = Random(1)
            repeat(500) {
                val d = random.nextInt(4)
                game.move(listOf(0, 0, 1, -1)[d], listOf(1, -1, 0, 0)[d])
                assertTrue(Game.solvable(size, game.tiles))
            }
        }
    }

    @Test fun newBoardsAreSolvableAndNotSolved() {
        for (size in Game.SIZES) repeat(300) {
            val game = Game.new(size, Random(it))
            assertTrue(Game.solvable(size, game.tiles))
            assertFalse(game.solved)
            assertEquals((0 until size * size).toList(), game.tiles.sorted())
        }
    }

    @Test fun tilesSlideTowardsTheGap() {
        val game = Game(3, board(1, 2, 3, 4, 0, 5, 6, 7, 8))
        assertTrue(game.move(-1, 0)) // the 7 below moves up
        assertArrayEquals(board(1, 2, 3, 4, 7, 5, 6, 0, 8), game.tiles)
        assertFalse(game.move(-1, 0)) // nothing below the gap
        assertTrue(game.move(0, 1)) // the 6 moves right
        assertArrayEquals(board(1, 2, 3, 4, 7, 5, 0, 6, 8), game.tiles)
        assertFalse(game.move(0, 1))
        assertEquals(2, game.moves)
    }

    @Test fun solvingStopsMovesAndClock() {
        val game = Game(3, board(1, 2, 3, 4, 5, 6, 0, 7, 8))
        game.addTime(1000)
        assertEquals(0, game.elapsedMs) // not started
        game.move(0, -1)
        game.addTime(1000)
        game.move(0, -1)
        assertTrue(game.solved)
        assertFalse(game.move(0, 1))
        game.addTime(1000)
        assertEquals(1000, game.elapsedMs)
    }

    @Test fun saveRoundTripsAndRejectsJunk() {
        val game = Game(3, board(1, 2, 3, 4, 0, 5, 6, 7, 8))
        game.move(-1, 0)
        game.addTime(1234)
        assertEquals(game.save(), Game.load(game.save())!!.save())
        assertNull(Game.load(""))
        assertNull(Game.load("3;1,2,3;0;0"))
        assertNull(Game.load("3;2,1,3,4,5,6,7,8,0;0;0"))
    }
}
