package io.github.djmcc34.mailslot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CacheTest {
    @get:Rule
    val temp = TemporaryFolder()
    private val a = Account(1, Service.GMAIL, "a@mail.example")
    private val b = Account(2, Service.YAHOO, "b@mail.example")

    private fun header(uid: Long) = Header(uid, "Tab\there", "x@y.example", "to", "back\\slash\nline\r", uid * 1000, uid % 2 == 0L, true)
    private fun listing(uids: LongProgression, more: Boolean = false) = Listing(5, uids.map(::header), more)

    @Test
    fun whatIsSavedComesBack() {
        val cache = Cache(temp.root)
        assertEquals(Listing(), cache.list(a, Box.INBOX))
        val l = listing(9L downTo 1L, true)
        cache.save(a, Box.INBOX, l)
        assertEquals(l, cache.list(a, Box.INBOX))
        assertEquals(Listing(), cache.list(b, Box.INBOX))
        val blocks = listOf(Words("a\n\tb\\n"), Link("", "https://x.example"), FileInfo("n", 5, "1.2"), Cut)
        cache.saveBody(a, Box.INBOX, l.headers[0], blocks)
        assertEquals(blocks, cache.body(a, Box.INBOX, 9))
        cache.saveBody(a, Box.INBOX, l.headers[1], emptyList())
        assertEquals(emptyList<Block>(), cache.body(a, Box.INBOX, 8))
        cache.save(a, Box.INBOX, listing(8L downTo 1L))
        assertNull(cache.body(a, Box.INBOX, 9))
        assertNotNull(cache.body(a, Box.INBOX, 8))
    }

    @Test
    fun keepsTheNewestHundredOverAllFolders() {
        val cache = Cache(temp.root)
        cache.save(a, Box.SENT, listing(1050L downTo 1001L)) // newer than everything in the inbox
        cache.save(a, Box.INBOX, listing(80L downTo 1L))
        assertEquals(50, cache.list(a, Box.SENT).headers.size)
        assertEquals((80L downTo 31L).toList(), cache.list(a, Box.INBOX).headers.map { it.uid })
        assertTrue(cache.list(a, Box.INBOX).more)
    }

    @Test
    fun removesTheOldestTextsWhenFull() {
        val cache = Cache(temp.root, maxBytes = 5000)
        cache.save(a, Box.INBOX, listing(5L downTo 1L))
        for (uid in listOf(3L, 1L, 2L, 4L)) cache.saveBody(a, Box.INBOX, header(uid), listOf(Words("x".repeat(1500))))
        assertTrue(cache.used() <= 5000)
        assertNull(cache.body(a, Box.INBOX, 1))
        assertNotNull(cache.body(a, Box.INBOX, 4))
    }

    @Test
    fun damagedFilesAreIgnored() {
        val cache = Cache(temp.root)
        cache.save(a, Box.INBOX, listing(2L downTo 1L))
        val file = temp.root.walk().first { it.name == "INBOX.txt" }
        for (bad in listOf("", "mail1", "mail1\n5", "mail1\n5\ttrue\nx", "other\n5\ttrue")) {
            file.writeText(bad)
            assertEquals(Listing(), cache.list(a, Box.INBOX))
        }
        cache.remove(a)
        assertEquals(0, cache.used())
        assertTrue(File(temp.root.path).exists())
    }

    @Test
    fun tellsWhatIsNew() {
        fun h(uid: Long, seen: Boolean = false) = Header(uid, "a", "a", "b", "s", uid, seen, false)
        val known = Listing(5, listOf(h(8), h(7)))
        assertEquals(listOf(10L), newMail(known, Listing(5, listOf(h(10), h(9, seen = true), h(8), h(7)))).map { it.uid })
        assertEquals(listOf(1L), newMail(Listing(5), Listing(5, listOf(h(1)))).map { it.uid })
        // Never fetched before, or renumbered by the server: everything would look new.
        assertEquals(emptyList<Header>(), newMail(Listing(), Listing(5, listOf(h(1)))))
        assertEquals(emptyList<Header>(), newMail(known, Listing(6, listOf(h(10)))))
    }

    @Test
    fun aNameFromAStrangerCantLeaveTheFolder() {
        assertEquals("_.._etc_passwd", safeName("../../etc/passwd"))
        assertEquals("file", safeName(" .. "))
        assertEquals("a_b.pdf", safeName("a\u0000b.pdf"))
        val long = safeName("x".repeat(300) + ".pdf")
        assertTrue(long.length <= 80 && long.endsWith(".pdf"))
    }
}
