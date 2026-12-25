package io.github.djmcc34.reversi

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GameTest {
    /** X is the side to move, O the other side. */
    private fun board(vararg rows: String): Board {
        val cells = rows.joinToString("")
        fun bits(c: Char) = cells.indices.filter { cells[it] == c }.fold(0L) { b, i -> b or (1L shl i) }
        return Board(bits('X'), bits('O'))
    }

    private fun cells(bits: Long) = (0..63).filter { bits ushr it and 1L != 0L }

    private fun perft(b: Board, depth: Int): Long {
        if (depth == 0) return 1
        val moves = cells(b.moves())
        if (moves.isEmpty()) return if (b.swapped().moves() == 0L) 1 else perft(b.swapped(), depth - 1)
        return moves.sumOf { perft(b.play(it)!!, depth - 1) }
    }

    @Test fun matchesKnownPositionCounts() {
        // Published move-generator counts for the standard start.
        listOf(4L, 12, 56, 244, 1396, 8200, 55092).forEachIndexed { i, n -> assertEquals(n, perft(Board.START, i + 1)) }
    }

    @Test fun openingMoves() {
        assertEquals(listOf(19, 26, 37, 44), cells(Board.START.moves()))
        assertNull(Board.START.play(0))
        assertNull(Board.START.play(27)) // taken
    }

    @Test fun flipsInAllDirections() {
        val b = board(
            "X..X..X.",
            ".O.O.O..",
            "..OOO...",
            "XOO.OOOX",
            "..OOO...",
            ".O.O.O..",
            "X..O..X.",
            "...X....",
        ).play(27)!!
        assertEquals(0L, b.own) // every O was flipped
    }

    @Test fun linesDoNotWrapAroundEdges() {
        val b = board(
            "........", "........", "......XO", "O.......", "........", "........", "........", "........",
        )
        assertEquals(0L, b.moves())
    }

    @Test fun passesWhenThereIsNoMove() {
        var passes = 0
        for (seed in 0 until 200) {
            val random = Random(seed)
            val game = Game(twoPlayers = true)
            while (!game.over) {
                val mover = game.blackToMove
                assertTrue(game.play(cells(game.board.moves()).random(random)))
                if (game.over) break
                assertEquals(game.passed, mover == game.blackToMove)
                if (game.passed) {
                    passes++
                    assertEquals(0L, game.board.swapped().moves())
                }
                assertEquals(game.save(), Game.load(game.save())!!.save())
                assertEquals(game.black, Game.load(game.save())!!.black)
            }
            assertEquals(0L, game.board.swapped().moves())
        }
        assertTrue(passes > 0)
    }

    @Test fun undoGoesBackToThePlayer() {
        val game = Game()
        assertFalse(game.undo())
        game.play(19)
        assertTrue(game.computerToMove)
        game.play(cells(game.board.moves()).first())
        assertTrue(game.undo())
        assertEquals(Board.START.own, game.black)
        assertNull(game.lastMove)
        game.twoPlayers = true
        game.play(19)
        game.play(cells(game.board.moves()).first())
        game.undo()
        assertEquals(19, game.lastMove)
    }

    @Test fun rejectsJunkSaves() {
        assertNull(Game.load(""))
        assertNull(Game.load("EASY;false;0"))
        assertNull(Game.load("EASY;false;99"))
    }

    private fun match(black: Computer, white: Computer): Int {
        val game = Game(twoPlayers = true)
        while (!game.over) game.play((if (game.blackToMove) black else white).choose(game.board))
        return java.lang.Long.bitCount(game.black).compareTo(java.lang.Long.bitCount(game.white))
    }

    /** Points for the stronger level, playing both colors. */
    private fun compare(strong: Level, weak: Level, pairs: Int) = (0 until pairs).sumOf {
        fun player(level: Level) = Computer(level, Random(it), limitMs = 5)
        match(player(strong), player(weak)) - match(player(weak), player(strong))
    }

    @Test fun levelsGetStronger() {
        assertTrue(compare(Level.MEDIUM, Level.EASY, 20) > 15)
        assertTrue(compare(Level.HARD, Level.MEDIUM, 10) > 5)
    }

    @Test fun keepsToItsTimeLimit() {
        val start = System.nanoTime()
        Computer(Level.HARD, limitMs = 200).choose(Board.START)
        assertTrue(System.nanoTime() - start < 1_000_000_000)
    }
}
