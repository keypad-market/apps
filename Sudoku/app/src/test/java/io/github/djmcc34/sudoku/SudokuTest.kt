package io.github.djmcc34.sudoku

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SudokuTest {
    private fun grid(s: String) = IntArray(81) { s[it].digitToIntOrNull() ?: 0 }

    private val classic =
        grid("530070000600195000098000060800060003400803001700020006060000280000419005000080079")
    private val classicSolved =
        grid("534678912672195348198342567859761423426853791713924856961537284287419635345286179")

    @Test
    fun solvesKnownPuzzle() {
        val found = solutions(classic)
        assertEquals(1, found.size)
        assertArrayEquals(classicSolved, found[0])
    }

    @Test
    fun reportsNoneAndMany() {
        assertEquals(0, solutions(classic.clone().also { it[2] = 5 }).size) // two 5s in a row
        // No duplicate, but no digit fits the last cell of the row.
        assertEquals(0, solutions(grid("123456780" + "000000009" + "0".repeat(63))).size)
        assertEquals(2, solutions(IntArray(81)).size)
    }

    @Test
    fun gradesByTechnique() {
        assertEquals(Level.EASY, grade(classic))
        // Published examples: X-wing (SudokuWiki), and one far beyond these techniques (Inkala 2010).
        assertEquals(
            Level.HARD,
            grade(grid("100000569492056108056109240009640801064010000218035604040500016905061402621000005")),
        )
        assertNull(
            grade(grid("005300000800000020070010500400005300010070006003200080060500009004000030000009700")),
        )
    }

    @Test
    fun generatesUniquePuzzlesOfTheRightGrade() {
        for (level in Level.entries) for (seed in 1..20) {
            val puzzle = generate(level, Random(seed))
            val found = solutions(puzzle.givens)
            assertEquals("$level $seed", 1, found.size)
            assertArrayEquals(puzzle.solution, found[0])
            assertEquals(level, grade(puzzle.givens))
            for (i in 0 until 81) {
                assertTrue(puzzle.givens[i] == 0 || puzzle.givens[i] == puzzle.solution[i])
            }
        }
    }

    @Test
    fun givensCountIsNotTheGrade() {
        // Medium and Hard are dug equally deep; only the techniques differ.
        val counts = listOf(Level.MEDIUM, Level.HARD).map { level ->
            (1..20).map { seed -> generate(level, Random(seed)).givens.count { it != 0 } }.toSet()
        }
        assertTrue(counts[0].intersect(counts[1]).isNotEmpty())
    }
}
