package io.github.djmcc34.dogear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTest {
    @Test fun savedAndLoaded() {
        val book = Book(3, "The\tFerry\n(2)", 339_000_000_000).apply {
            pages = 400
            page = 11
            zoom = 2.5f
            left = 12.5f
            top = 300f
            bookmarks += listOf(20, 4)
        }
        val shelf = Shelf.load(Shelf(mutableListOf(book, Book(1, "Bus", 5))).save())!!
        assertEquals(4, shelf.nextId())
        assertEquals(listOf("The Ferry (2)", "Bus"), shelf.books.map { it.name })
        shelf.books[0].let {
            assertEquals(339_000_000_000, it.size)
            assertEquals(listOf(400, 11), listOf(it.pages, it.page))
            assertEquals(listOf(2.5f, 12.5f, 300f), listOf(it.zoom, it.left, it.top))
            assertEquals(listOf(4, 20), it.bookmarks.toList())
        }
        assertTrue(shelf.books[1].bookmarks.isEmpty())
    }

    @Test fun typesAreKeptAndOldListsStillRead() {
        val shelf = Shelf.load(Shelf(mutableListOf(Book(1, "a", 1, "docx"), Book(2, "b", 1, "png"))).save())!!
        assertEquals(listOf(Kind.WORD, Kind.PICTURE), shelf.books.map { it.kind })
        val old = Shelf.load("dogear 1\n4\t99\t10\t3\t1.5\t2.0\t7.0\t1,2\tThe Ferry")!!.books.single()
        assertEquals(listOf("pdf", "The Ferry", "3", "1.5"), listOf(old.type, old.name, "${old.page}", "${old.zoom}"))
        assertEquals(listOf(1, 2), old.bookmarks.toList())
    }

    @Test fun emptyShelf() = assertTrue(Shelf.load(Shelf().save())!!.books.isEmpty())

    @Test fun unfinishedPlaceIsSavedAsTheStart() {
        val book = Book(1, "a", 1).apply { top = Float.POSITIVE_INFINITY }
        assertEquals(0f, Shelf.load(Shelf(mutableListOf(book)).save())!!.books[0].top, 0f)
    }

    @Test fun damagedSaves() {
        assertNull(Shelf.load(""))
        assertNull(Shelf.load("something else"))
        val books = Shelf.load("dogear 1\nx\n1\t5\t-2\tq\t99\tNaN\t\t1,z\tBus\n1\t5\t1\t1\t1\t1\t1\t\tTwice")!!.books
        assertEquals(1, books.size)
        assertEquals(listOf(0f, 0f, 0f, 1f), books[0].run { listOf(page.toFloat(), left, top, zoom) })
        assertEquals(listOf(1), books[0].bookmarks.toList())
    }

    @Test fun sameBytes() {
        val a = ByteArray(200_000) { it.toByte() }
        assertTrue(same(a.inputStream(), a.copyOf().inputStream()))
        assertFalse(same(a.inputStream(), a.copyOf().also { it[199_999] = 7 }.inputStream()))
        assertFalse(same(a.inputStream(), a.copyOf(199_999).inputStream()))
    }
}
