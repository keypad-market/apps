package io.github.djmcc34.puzzlebox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PuzzleTest {
    @Test
    fun directionsFollowThePhonesKeypad() {
        val numberPad = mapOf(1 to '7', 2 to '8', 3 to '9', 4 to '4', 6 to '6', 7 to '1', 8 to '2', 9 to '3')
        for ((phone, pad) in numberPad) assertEquals(Engine.KEYPAD or pad.code, digitKey(phone, Digits.DIRECTIONS))
        assertEquals(Engine.SELECT, digitKey(5, Digits.DIRECTIONS))
        assertNull(digitKey(0, Digits.DIRECTIONS))
    }

    @Test
    fun arrowsAndNumbers() {
        assertEquals(listOf(null, null, Engine.UP, null, Engine.LEFT, Engine.SELECT, Engine.RIGHT, null, Engine.DOWN, null), (0..9).map { digitKey(it, Digits.ARROWS) })
        assertEquals('7'.code, digitKey(7, Digits.NUMBERS))
        assertEquals(Engine.CLEAR, digitKey(0, Digits.NUMBERS))
    }
}
