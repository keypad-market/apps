package io.github.djmcc34.rabbithole

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WikiTest {
    @get:Rule val folder = TemporaryFolder()

    private val head = """{"parse":{"title":"Ab","revid":12,"tocdata":{"sections":[
        {"tocLevel":1,"index":"1","line":"<i>One</i>","anchor":"One"},{"tocLevel":2,"index":"2","line":"Deep","anchor":"Deep"},
        {"tocLevel":1,"index":"T-1","line":"From a template","anchor":"T"},{"tocLevel":1,"index":"3","line":"Two","anchor":"Two"}]}}}"""

    @Test
    fun readsJson() {
        assertEquals(mapOf("a" to listOf(1.0, -2.5e3, true, null), "b" to "x\"\\\n\u00e9/"), parseJson(" {\"a\":[1,-2.5e3,true,null],\"b\":\"x\\\"\\\\\\n\\u00e9\\/\"} "))
        for (bad in listOf("", "{", "[1,", "\"abc", "{\"a\" 1}", "[1] x", "nul", "\"\\u12\"", "[".repeat(5000))) assertThrows(bad, BadAnswer::class.java) { parseJson(bad) }
    }

    @Test
    fun readsTheContents() {
        val article = readHead("en", head, 5)
        assertEquals(listOf("0", "1", "3"), article.parts.map { it.section })
        assertEquals(listOf("One 1", "Deep 1", "From a template 1", "Two 2"), article.contents.map { "${it.title} ${it.part}" })
        assertEquals("https://en.wikipedia.org/w/api.php?format=json&formatversion=2&action=parse&disablelimitreport=1&disableeditsection=1&prop=text&section=3&oldid=12", partUrl(article, 2))
    }

    @Test
    fun knowsTheErrors() {
        assertThrows(Missing::class.java) { readPart("""{"error":{"code":"missingtitle"}}""") }
        assertThrows(Busy::class.java) { readPart("""{"error":{"code":"ratelimited"}}""") }
        assertThrows(BadAnswer::class.java) { readPart("""{"error":{"code":"else"}}""") }
        assertThrows(BadAnswer::class.java) { readPart("<html>Sign in to this Wi-Fi</html>") }
        assertThrows(BadAnswer::class.java) { readFound("[]") }
    }

    @Test
    fun aWholeArticleHasAllParts() {
        val article = readWhole("en", Answers.text("full_full"), 5)
        assertTrue(article.parts.size > 5)
        assertTrue(article.parts[0].blocks!!.first { it.kind == 'P' }.text.startsWith("Haiku"))
        for (entry in article.contents) assertTrue(entry.title, article.parts[entry.part].blocks!!.any { it.kind == 'H' && it.target == entry.anchor })
    }

    @Test
    fun savedArticlesComeBackTheSame() {
        val store = Store(folder.newFolder(), folder.newFolder())
        val key = Key("en", "Haiku")
        val article = readWhole("en", Answers.text("full_full"), 5)
        store.save(key, article)
        fun all(a: Article) = a.parts.joinToString("\n") { p -> p.title + p.blocks!!.joinToString("\n") { b -> "${b.kind}${b.level}${b.text}${b.target}" + b.spans.joinToString { "${it.start} ${it.end} ${it.kind} ${it.target}" } } }
        assertEquals(all(article), all(store.saved(key)!!))
        assertTrue(store.isSaved(key))
        store.removeSaved(key)
        assertNull(store.saved(key))
    }

    @Test
    fun theCacheStaysSmallAndSavedArticlesStay() {
        val saved = folder.newFolder()
        val cache = folder.newFolder()
        val store = Store(saved, cache, 100_000)
        store.save(Key("en", "Saved"), readHead("en", head, 5))
        val blocks = listOf(Block('P', 0, "x".repeat(9_000)))
        for (i in 1..30) {
            val key = Key("en", "A$i")
            val article = readHead("en", head, 5)
            store.keepHead(key, article)
            store.keepPart(key, article, 0, blocks)
            cache.listFiles()!!.filter { it.lastModified() > 1_000_000L }.forEach { it.setLastModified(i * 10_000L) } // as if time went by
            assertTrue(store.cacheSize() <= 100_000)
        }
        assertNull(store.cachedHead(Key("en", "A1")))
        val last = store.cachedHead(Key("en", "A30"))!!
        assertEquals(blocks[0].text, store.cachedPart(Key("en", "A30"), last, 0)!!.single().text)
        store.clearCache()
        assertEquals(0L, store.cacheSize())
        assertTrue(store.isSaved(Key("en", "Saved")))
    }

    @Test
    fun damagedFilesAreIgnored() {
        val saved = folder.newFolder()
        val store = Store(saved, folder.newFolder())
        val key = Key("en", "Ab")
        store.save(key, readWhole("en", Answers.text("full_full"), 5))
        val file = saved.listFiles()!!.single()
        file.writeBytes(file.readBytes().copyOf(3000))
        assertNull(store.saved(key))
        file.writeBytes(ByteArray(0))
        assertNull(store.saved(key))
    }

    @Test
    fun theListsComeBack() {
        val shelf = Shelf()
        for (i in 1..150) shelf.read(Key("en", "A$i"))
        shelf.read(Key("he", "ירושלים"))
        shelf.saved = listOf(Key("fr", "Écluse"))
        val again = Shelf.decode(shelf.encode())
        assertEquals(KEPT, again.history.size)
        assertEquals(Key("he", "ירושלים"), again.history[0])
        assertEquals(shelf.saved, again.saved)
        assertFalse(Shelf.decode("").history.isNotEmpty())
    }

    @Test
    fun languagesAreComplete() {
        val all = readLanguages(File("src/main/assets/languages.txt").readText())
        assertTrue(all.size > 100 && all[0].code == "en" && all[1].code == "simple")
        assertTrue(all.single { it.code == "ar" }.rightToLeft)
        assertEquals(all.size, all.map { it.code }.toSet().size)
    }

    @Test
    fun webAddresses() {
        assertEquals("https://en.wikipedia.org/wiki/Mercury_(planet)", webAddress("en", "Mercury (planet)"))
        assertEquals("https://en.wikipedia.org/wiki/C%2B%2B", webAddress("en", "C++"))
        assertTrue(titlesUrl("en", "a&b c").endsWith("q=a%26b+c"))
    }
}
