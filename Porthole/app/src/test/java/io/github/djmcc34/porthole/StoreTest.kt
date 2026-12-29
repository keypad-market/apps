package io.github.djmcc34.porthole

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class StoreTest {
    @Test
    fun bookmarksComeBackAsSaved() {
        val list = listOf(Bookmark("One\ttwo\nthree", "https://a.com"), Bookmark("", "https://b.com/x"))
        val saved = Bookmarks.write(list)
        assertEquals(false, saved.endsWith("\n"))
        assertEquals(
            listOf(Bookmark("One two three", "https://a.com"), Bookmark("https://b.com/x", "https://b.com/x")),
            Bookmarks.read(saved),
        )
        assertEquals(emptyList<Bookmark>(), Bookmarks.read(""))
        assertEquals(emptyList<Bookmark>(), Bookmarks.read("javascript:alert(1)\tx"))
    }

    @Test
    fun pruneDeletesEverythingButTheKeptFiles() {
        val root = Files.createTempDirectory("clean").toFile()
        fun make(path: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText("x") }
        val kept = make("Default/Cookies")
        make("Default/History")
        make("Default/Local Storage/leveldb/1.log")
        make("other/file")
        Clean.prune(root, setOf(kept))
        assertEquals(listOf("Default", "Default${File.separator}Cookies"), root.walk().drop(1).map { it.relativeTo(root).path }.sorted().toList())
        Clean.prune(root, emptySet())
        assertEquals(0, root.list()!!.size)
        root.delete()
    }
}
