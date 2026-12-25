package io.github.djmcc34.sudoku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GameTest {
    private val puzzle = generate(Level.EASY, Random(1))
    private val game = Game(puzzle)
    private val empty = puzzle.givens.indexOf(0)

    private fun Game.goTo(i: Int) {
        while (cursor / 9 != i / 9) move(1, 0)
        while (cursor % 9 != i % 9) move(0, 1)
    }

    private fun Game.solveAllBut(skip: Int) {
        for (i in 0 until 81) if (!isGiven(i) && i != skip) {
            goTo(i)
            enter(puzzle.solution[i])
        }
    }

    @Test
    fun cursorWraps() {
        game.goTo(0)
        game.move(-1, 0)
        assertEquals(72, game.cursor)
        game.move(0, -1)
        assertEquals(80, game.cursor)
        game.move(1, 0)
        assertEquals(8, game.cursor)
        game.move(0, 1)
        assertEquals(0, game.cursor)
    }

    @Test
    fun givensCannotChange() {
        val given = puzzle.givens.indexOfFirst { it != 0 }
        game.goTo(given)
        game.enter(puzzle.givens[given] % 9 + 1)
        game.erase()
        assertEquals(puzzle.givens[given], game.values[given])
        assertFalse(game.hasProgress)
    }

    @Test
    fun undoRestoresNotesReplacedByAValue() {
        game.goTo(empty)
        game.pencil = true
        game.enter(1)
        game.enter(9)
        game.pencil = false
        game.enter(5)
        assertEquals(0, game.notes[empty])
        game.move(1, 1)
        game.undo()
        assertEquals(empty, game.cursor)
        assertEquals(0, game.values[empty])
        assertEquals(0b100000001, game.notes[empty])
        repeat(5) { game.undo() }
        assertEquals(0, game.notes[empty])
    }

    @Test
    fun checkFlagsOnlyWrongEntriesUntilChanged() {
        game.goTo(empty)
        game.enter(puzzle.solution[empty] % 9 + 1)
        assertEquals(1, game.check())
        assertTrue(game.wrong[empty])
        game.enter(puzzle.solution[empty])
        assertFalse(game.wrong[empty])
        assertEquals(0, game.check())
    }

    @Test
    fun winningStopsTheClockAndLocksTheBoard() {
        game.solveAllBut(empty)
        game.goTo(empty)
        game.enter(puzzle.solution[empty] % 9 + 1)
        assertTrue(game.full && !game.solved)
        game.enter(puzzle.solution[empty])
        assertTrue(game.solved)
        game.addTime(1000)
        game.erase()
        game.undo()
        assertTrue(game.solved)
        assertEquals(0, game.elapsedMs)
    }

    @Test
    fun saveRoundTripKeepsEverything() {
        assertEquals(game.save(), Game.load(game.save())!!.save())
        game.goTo(empty)
        game.pencil = true
        game.enter(3)
        game.pencil = false
        game.enter(puzzle.solution[empty] % 9 + 1)
        game.check()
        game.pencil = true
        game.addTime(1234)
        val loaded = Game.load(game.save())!!
        assertEquals(game.save(), loaded.save())
        loaded.undo()
        assertEquals(0b100, loaded.notes[empty])
    }

    @Test
    fun rejectsBadSaves() {
        assertNull(Game.load(""))
        assertNull(Game.load("junk;1;2"))
        assertNull(Game.load(game.save().substringBeforeLast(";")))
    }
}
