package io.github.djmcc34.translate

import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.zip.GZIPOutputStream

class TranslateTest {
    @get:Rule val temp = TemporaryFolder()
    private val root get() = temp.root

    // === SECTION: The list of languages ===

    private val languages = parseLanguages(File("src/main/assets/languages.txt").readText())

    @Test fun everyLanguageIsComplete() {
        assertTrue(languages.size > 50)
        assertEquals(languages.size, languages.map { it.code }.toSet().size)
        assertEquals(languages.map { it.name }.sorted(), languages.map { it.name })
        for (l in languages) {
            for (way in listOf(TO, FROM)) for (kind in listOf("model", "vocab", "lex")) assertEquals(l.name, 1, l.parts.count { it.name == "$way.$kind" })
            for (p in l.parts) {
                assertTrue(p.path, p.path.startsWith("models/") && p.path.endsWith(".gz"))
                assertTrue(p.path, p.packed in 1000..100_000_000 && p.unpacked in p.packed..200_000_000)
                assertEquals(16, Base64.getDecoder().decode(p.md5).size)
            }
            assertTrue(l.name, l.download in 20_000_000..150_000_000)
        }
        assertTrue(languages.map { it.code }.containsAll(listOf("es", "fr", "de", "pt")))
        assertFalse(languages.any { it.code == "sw" }) // from a model for non-commercial use
        assertEquals("Hant", languages.first { it.code == "zh_hant" }.locale.script)
    }

    // === SECTION: Downloading ===

    private val contents = mapOf("a" to ByteArray(200_000) { (it * 7).toByte() }, "b" to "words".toByteArray())
    private lateinit var packed: MutableMap<String, ByteArray>
    private lateinit var language: Language
    private val asked = ArrayList<String>()

    @Before fun pack() {
        packed = contents.mapValues { (_, bytes) -> ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray() }.toMutableMap()
        language = Language("xx", "Test", contents.map { (name, bytes) ->
            Part(TO, name, name, packed[name]!!.size.toLong(), bytes.size.toLong(), Base64.getEncoder().encodeToString(MessageDigest.getInstance("MD5").digest(packed[name]!!)))
        })
    }

    private fun get(stopped: () -> Boolean = { false }, progress: (Long) -> Unit = {}) =
        download(language, root, { asked += it; packed[it]!!.inputStream() }, stopped, progress)

    @Test fun downloads() {
        val steps = ArrayList<Long>()
        assertEquals(language.size, missing(language, root))
        get(progress = { steps += it })
        assertArrayEquals(contents["a"], File(root, "xx/to.a").readBytes())
        assertArrayEquals(contents["b"], File(root, "xx/to.b").readBytes())
        assertEquals(steps.sorted(), steps)
        assertEquals(language.download, steps.last())
        assertEquals(language.size, onDisk(language, root))
        assertEquals(listOf(language), installed(listOf(language), root))
        assertEquals(listOf("xx"), root.list()!!.toList())
        assertTrue(delete(language, root))
        assertEquals(0, root.list()!!.size)
    }

    @Test fun damagedFilesAreNotUsed() {
        val good = packed["b"]!!
        packed["b"] = good.copyOf().also { it[4] = 9 } // still unpacks: only the checksum tells
        assertThrows(Damaged::class.java) { get() }
        assertTrue(installed(listOf(language), root).isEmpty())
        packed["b"] = good.copyOf(good.size - 9) // the connection ended early
        assertThrows(IOException::class.java) { get() }
        assertTrue(installed(listOf(language), root).isEmpty())
        assertTrue(onDisk(language, root) >= 200_000)
        // Then it goes on with the missing file only.
        packed["b"] = good
        asked.clear()
        assertEquals(5L, missing(language, root))
        get()
        assertEquals(listOf("b"), asked)
        assertArrayEquals(contents["b"], File(root, "xx/to.b").readBytes())
    }

    @Test fun tooLargeIsStopped() {
        val p = language.parts[0]
        language = Language("xx", "Test", listOf(Part(TO, "a", "a", p.packed, 1000, p.md5)))
        assertThrows(Damaged::class.java) { get() }
        assertTrue(File(root, "xx.part/to.a.new").length() <= 1000)
    }

    @Test fun canBeStopped() {
        var reads = 0
        assertThrows(Stopped::class.java) { get(stopped = { ++reads > 1 }) }
        assertTrue(installed(listOf(language), root).isEmpty())
        assertTrue(delete(language, root)) // also what is only half there
        assertEquals(0, root.list()!!.size)
    }

    // === SECTION: Sentences ===

    private fun marked(text: String, from: Locale, to: Locale) = translateText(text, from, to) { "[$it]" }

    @Test fun oneSentenceAtATime() {
        val es = Locale("es")
        assertEquals("[Hello.] [Where is it?]", marked("Hello.  Where is it? ", Locale.ENGLISH, es))
        assertEquals("[One]\n\n[Two.] [Three]", marked("One\n\nTwo. Three", Locale.ENGLISH, es))
        assertEquals("[It costs 3.50 now.]", marked("It costs 3.50 now.", Locale.ENGLISH, es))
        assertEquals("[你好。] [火车站在哪里？]", marked("你好。火车站在哪里？", Locale.CHINESE, Locale.ENGLISH))
        assertEquals("[Hello.][Bye.]", marked("Hello. Bye.", Locale.ENGLISH, Locale.forLanguageTag("zh-Hant")))
        assertEquals("", marked("  ", Locale.ENGLISH, es))
    }

    // === SECTION: History and favorites ===

    private fun entry(source: String, favorite: Boolean = false) = Saved("es", true, source, "r-$source", favorite)

    @Test fun historyKeepsTheNewestAndAllFavorites() {
        val shelf = Shelf()
        shelf.add(entry("star"))
        shelf.toggle(entry("star"))
        for (i in 1..KEPT + 5) shelf.add(entry("$i"))
        assertEquals(KEPT + 1, shelf.all.size)
        assertEquals("${KEPT + 5}", shelf.all.first().source)
        assertEquals(listOf("star"), shelf.favorites.map { it.source })
        shelf.add(entry("star")) // again: first, once, and still a favorite
        assertEquals(entry("star", true), shelf.all.first())
        assertEquals(1, shelf.all.count { it.source == "star" })
        shelf.add(Saved("es", false, "star", "other way"))
        assertFalse(shelf.isFavorite(Saved("es", false, "star", "")))
        shelf.clearHistory()
        assertEquals(listOf(entry("star", true)), shelf.all)
        shelf.toggle(entry("star"))
        assertTrue(shelf.favorites.isEmpty())
        shelf.remove(entry("star"))
        assertTrue(shelf.all.isEmpty())
    }

    @Test fun savedAndReadAgain() {
        val shelf = Shelf(listOf(Saved("es", true, "a\tb\nc\\n\r", "¿Qué? 你好 \\", true), Saved("zh_hant", false, "x", "")))
        assertEquals(shelf.all, Shelf.decode(shelf.encode()).all)
        assertTrue(Shelf.decode("").all.isEmpty())
        assertEquals(1, Shelf.decode("1\nbroken\nes\tto\t\ta\tb").all.size)
        assertEquals("1", Shelf().encode())
    }
}
