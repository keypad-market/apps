package io.github.djmcc34.shopping

import org.junit.Assert.*
import org.junit.Test

class ListsTest {
    private fun list(vararg names: String) = ShoppingList("Test").apply { names.forEach { add(it) } }
    private fun ShoppingList.show() = items.joinToString(" ") { (if (it.checked) "-" else "") + it.name }

    @Test fun checkedItemsGoToTheBottom() {
        val list = list("a", "b", "c")
        list.toggle(0)
        assertEquals("b c -a", list.show())
        list.toggle(0)
        assertEquals("c -a -b", list.show())
        list.add("d")
        assertEquals("c d -a -b", list.show())
        list.toggle(2)
        assertEquals("c d a -b", list.show())
    }

    @Test fun movingStaysOnItsSideOfTheLine() {
        val list = list("a", "b", "c", "d")
        list.toggle(3)
        list.toggle(2)
        assertEquals("a b -d -c", list.show())
        assertEquals(1, list.move(0, 1))
        assertEquals("b a -d -c", list.show())
        assertEquals(1, list.move(1, 1))
        assertEquals(2, list.move(2, -1))
        assertEquals(3, list.move(2, 1))
        assertEquals("b a -c -d", list.show())
        assertEquals(0, list.move(0, -1))
    }

    @Test fun addingAgainReusesTheItem() {
        val list = list("Milk", "Eggs")
        assertEquals(0, list.add("milk"))
        list.toggle(0)
        assertEquals("Eggs -Milk", list.show())
        assertEquals(1, list.add("MILK"))
        assertEquals("Eggs Milk", list.show())
    }

    @Test fun quantitiesAndClearing() {
        val list = list("a", "b")
        list.changeQuantity(0, -1)
        assertEquals(0, list.items[0].quantity)
        repeat(200) { list.changeQuantity(0, 1) }
        assertEquals(MAX_QUANTITY, list.items[0].quantity)
        list.toggle(0)
        list.clearChecked()
        assertEquals("b", list.show())
    }

    @Test fun suggestions() {
        val list = list("Brown bread", "Butter", "Milk")
        list.items.clear()
        list.toggleRegular("Bread rolls")
        assertEquals(listOf("Bread rolls", "Butter", "Brown bread"), list.suggest("b", 5))
        assertEquals(listOf("Bread rolls", "Brown bread"), list.suggest("bread", 5))
        assertEquals(1, list.suggest("b", 1).size)
        assertTrue(list.suggest(" ", 5).isEmpty())
        assertTrue(list.suggest("milk", 5).isEmpty()) // already typed in full
        list.toggleRegular("bread ROLLS")
        assertTrue(list.regulars.isEmpty())
    }

    @Test fun saveKeepsEverything() {
        val lists = Lists(arrayListOf(list("a;b", "I;1", "c")))
        lists.list.toggle(0)
        lists.list.changeQuantity(0, 3)
        lists.list.toggleRegular("Rice")
        lists.add("Empty")
        val saved = lists.save()
        assertFalse(saved.endsWith("\n")) // preferences would change it
        val loaded = Lists.load(saved)!!
        assertEquals(saved, loaded.save())
        assertEquals(1, loaded.current)
        assertEquals("I;1 c -a;b", loaded.all[0].show())
        assertEquals(3, loaded.all[0].items[0].quantity)
        assertNull(Lists.load(""))
        assertNull(Lists.load("0\nend"))
        assertNull(Lists.load(saved.dropLast(5)))
    }

    @Test fun deletingListsKeepsOne() {
        val lists = Lists(arrayListOf(ShoppingList("a"), ShoppingList("b")), 1)
        lists.deleteCurrent()
        assertEquals(0, lists.current)
        lists.deleteCurrent()
        assertEquals(1, lists.all.size)
    }
}
