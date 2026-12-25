package io.github.djmcc34.yacht

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class GameTest {
    private fun check(category: Category, points: Int, vararg dice: Int) =
        assertEquals("$category ${dice.toList()}", points, category.score(dice.toList()))

    @Test fun numbers() {
        check(Category.ONES, 2, 1, 1, 2, 4, 6)
        check(Category.TWOS, 6, 2, 3, 2, 5, 2)
        check(Category.THREES, 0, 1, 2, 4, 5, 6)
        check(Category.FOURS, 16, 4, 4, 4, 4, 1)
        check(Category.FIVES, 5, 5, 1, 2, 3, 4)
        check(Category.SIXES, 30, 6, 6, 6, 6, 6)
    }

    @Test fun fullHouse() {
        check(Category.FULL_HOUSE, 16, 2, 4, 2, 4, 4)
        check(Category.FULL_HOUSE, 0, 3, 3, 3, 3, 3)
        check(Category.FULL_HOUSE, 0, 3, 3, 3, 3, 1)
        check(Category.FULL_HOUSE, 0, 3, 3, 1, 1, 2)
    }

    @Test fun fourOfAKind() {
        check(Category.FOUR_OF_A_KIND, 24, 6, 6, 1, 6, 6)
        check(Category.FOUR_OF_A_KIND, 12, 3, 3, 3, 3, 3)
        check(Category.FOUR_OF_A_KIND, 0, 3, 3, 3, 2, 2)
    }

    @Test fun straights() {
        check(Category.LITTLE_STRAIGHT, 30, 5, 3, 1, 2, 4)
        check(Category.LITTLE_STRAIGHT, 0, 2, 3, 4, 5, 6)
        check(Category.LITTLE_STRAIGHT, 0, 1, 2, 3, 4, 6)
        check(Category.BIG_STRAIGHT, 30, 6, 3, 5, 2, 4)
        check(Category.BIG_STRAIGHT, 0, 1, 2, 3, 4, 5)
        check(Category.BIG_STRAIGHT, 0, 2, 3, 4, 5, 5)
    }

    @Test fun choiceAndYacht() {
        check(Category.CHOICE, 19, 1, 3, 4, 5, 6)
        check(Category.YACHT, 50, 4, 4, 4, 4, 4)
        check(Category.YACHT, 0, 4, 4, 4, 4, 5)
    }

    @Test fun threeRollsKeepingHeldDice() {
        val game = Game(1, Random(1))
        assertFalse(game.toggle(0)) // nothing rolled yet
        assertNull(game.preview(Category.CHOICE))
        repeat(ROLLS) {
            val kept = game.dice[0]
            if (it > 0 && !game.held[0]) game.toggle(0)
            assertTrue(game.roll())
            if (it > 0) assertEquals(kept, game.dice[0])
            assertTrue(game.dice.all { die -> die in 1..6 })
        }
        assertFalse(game.roll())
    }

    @Test fun cannotRollWithEverythingHeld() {
        val game = Game(1, Random(1))
        game.roll()
        for (i in 0 until DICE) game.toggle(i)
        assertFalse(game.roll())
        assertEquals(1, game.rolls)
    }

    @Test fun undoRestoresTheTurnUntilTheNextRoll() {
        val game = Game(2, Random(1))
        game.roll()
        game.toggle(2)
        val before = game.save()
        assertTrue(game.score(Category.CHOICE))
        assertEquals(1, game.player)
        assertTrue(game.undo())
        assertEquals(before, game.save())
        assertFalse(game.undo())
        game.score(Category.CHOICE)
        game.roll()
        assertFalse(game.undo())
    }

    @Test fun everyCategoryIsFilledOnce() {
        val game = Game(3, Random(1))
        for (category in Category.entries) repeat(3) {
            assertFalse(game.over)
            assertEquals(it, game.player)
            game.roll()
            assertTrue(game.score(category))
        }
        assertTrue(game.over)
        assertFalse(game.roll())
        game.undo() // even the last score
        assertFalse(game.over)
        assertFalse(game.score(Category.ONES))
    }

    @Test fun saveKeepsDiceRollsAndUndo() {
        val game = Game(2, Random(1))
        game.roll()
        game.toggle(1)
        assertEquals(game.save(), Game.load(game.save())!!.save())
        game.score(Category.ONES)
        val loaded = Game.load(game.save())!!
        assertEquals(game.save(), loaded.save())
        assertTrue(loaded.undo())
        assertEquals(1, loaded.rolls)
        assertNull(Game.load(""))
        assertNull(Game.load("1,2;0;11111;00000;0;-"))
    }
}
