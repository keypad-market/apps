package io.github.djmcc34.thumbindex

import org.junit.Assert.assertEquals
import org.junit.Test

class ShelfTest {
    @Test
    fun keepsTheNewestFirst() {
        val shelf = Shelf()
        for (i in 1..150) shelf.add("w$i")
        assertEquals(KEPT, shelf.history.size)
        shelf.add("w100")
        assertEquals(listOf("w100", "w150"), shelf.history.take(2))
        assertEquals(KEPT, shelf.history.toSet().size)
    }

    @Test
    fun comesBackAsItWas() {
        val shelf = Shelf()
        listOf("don't", "crème brûlée", "f", "h").forEach(shelf::add)
        shelf.toggle("f")
        shelf.toggle("ice cream")
        shelf.toggle("f")
        val again = Shelf.decode(shelf.encode())
        assertEquals(shelf.history, again.history)
        assertEquals(listOf("ice cream"), again.favorites)
        assertEquals(emptyList<String>(), Shelf.decode("").history)
    }
}
