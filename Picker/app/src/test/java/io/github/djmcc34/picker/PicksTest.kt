package io.github.djmcc34.picker

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PicksTest {
    @Test fun diceCoverExactlyTheirSides() {
        for (sides in SIDES) for (count in 1..MAX_DICE) {
            val random = Random(sides)
            val seen = HashSet<Int>()
            repeat(500) { seen += rollDice(count, sides, random).also { assertEquals(count, it.size) } }
            assertEquals((1..sides).toSet(), seen)
        }
    }

    @Test fun numbersIncludeBothEnds() {
        fun seen(a: Int, b: Int) = List(500) { numberBetween(a, b, Random(it)) }.toSortedSet().toList()
        assertEquals(listOf(3, 4, 5, 6), seen(3, 6))
        assertEquals(listOf(3, 4, 5, 6), seen(6, 3))
        assertEquals(listOf(7), seen(7, 7))
        assertTrue(numberBetween(0, MAX_NUMBER) in 0..MAX_NUMBER)
    }

    private fun list(vararg names: String) = PickList("Test").apply { names.forEach { choices += Choice(it) } }

    @Test fun noRepeatPicksEverythingOnce() {
        val list = list("a", "b", "c", "a")
        list.noRepeat = true
        assertEquals(listOf("a", "a", "b", "c"), List(4) { list.pick(Random(it))!! }.sorted())
        assertEquals(0, list.left)
        assertNull(list.pick())
        list.startOver()
        assertNotNull(list.pick())
        assertEquals(3, list.left)
    }

    @Test fun repeatsLeaveNoTrace() {
        val list = list("a", "b")
        assertEquals(setOf("a", "b"), List(50) { list.pick(Random(it)) }.toSet())
        assertEquals(2, list.left)
        assertNull(list().pick())
    }

    @Test fun saveKeepsPickedOnes() {
        val list = list("Pizza; large", "1x", "")
        list.noRepeat = true
        list.pick(Random(1))
        val saved = save(listOf(list, PickList("Empty")))
        assertEquals(saved, save(load(saved)!!))
        assertEquals(2, load(saved)!![0].left)
        assertEquals(0, load(save(emptyList()))!!.size)
        assertNull(load(""))
        assertNull(load("C0x\nend"))
    }
}
