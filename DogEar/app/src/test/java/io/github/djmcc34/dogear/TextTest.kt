package io.github.djmcc34.dogear

import java.io.File
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    private fun <T> lines(bytes: ByteArray, encoding: String, longest: Int = 4000, use: (Lines) -> T): T {
        val file = File.createTempFile("dogear", ".txt")
        try {
            file.writeBytes(bytes)
            return Lines(file, encoding, longest).use {
                it.read()
                use(it)
            }
        } finally {
            file.delete()
        }
    }

    private fun Lines.all() = (0 until count).map(::line)

    @Test fun allEncodingsAndLineBreaks() {
        val text = "Größe\r\nsecond\rthird\n\nlast"
        for (e in listOf("UTF-8", "UTF-16LE", "UTF-16BE", "windows-1252")) {
            val bytes = text.toByteArray(Charset.forName(e))
            assertEquals(e, listOf("Größe", "second", "third", "", "last"), lines(bytes, e) { it.all() })
            assertEquals(e, encodingOf(bytes))
        }
        val marked = byteArrayOf(-17, -69, -65) + "x".toByteArray()
        assertEquals(listOf("x"), lines(marked, encodingOf(marked)) { it.all() })
        val wide = "\uFEFFПривет".toByteArray(Charsets.UTF_16LE)
        assertEquals("UTF-16LE", encodingOf(wide))
        assertEquals(listOf("Привет"), lines(wide, "UTF-16LE") { it.all() })
        assertEquals("UTF-8", encodingOf("Привет".toByteArray().copyOf(11))) // cut in a letter
    }

    @Test fun emptyFile() = lines(ByteArray(0), "UTF-8") {
        assertEquals(0, it.count)
        assertTrue(it.complete)
        assertEquals("", it.line(0))
        assertEquals(0f, it.place(0), 0f)
    }

    @Test fun largeFile() {
        val all = List(150_000) { "Line $it ${"ü".repeat(it % 70)}" }
        lines(all.joinToString("\n").toByteArray(), "UTF-8") {
            assertEquals(all.size, it.count)
            for (i in listOf(0, 63, 64, 65, 99_999, 149_999, 5, 149_998)) assertEquals(all[i], it.line(i))
            // Going from chunk to chunk meets every line once.
            var i = 0
            val met = buildString { while (i < it.count) { append(it.around(i)); i = it.after(i) } }
            assertEquals(all.joinToString("\n"), met)
            assertEquals(0.5f, it.place(75_000), 0.01f)
            for (p in listOf(0f, 0.25f, 0.9f)) assertEquals(p, it.place(it.lineAt(p)), 0.001f)
            assertEquals(it.count - 1, it.lineAt(1f))
        }
    }

    @Test fun endlessLinesAreCutBetweenLetters() {
        for (text in listOf("ab ü€😀".repeat(20_000), "😀".repeat(30_000), "x€".repeat(30_000))) for (e in listOf("UTF-8", "UTF-16LE")) {
            lines(text.toByteArray(Charset.forName(e)), e) {
                assertTrue(it.count > 10)
                assertEquals(text, it.all().joinToString(""))
            }
        }
    }

    @Test fun linesLongerThanTheBuffer() {
        val all = listOf("a".repeat(300_000), "b", "c".repeat(65_536))
        lines(all.joinToString("\n").toByteArray(), "UTF-8", Int.MAX_VALUE) { assertEquals(all, it.all()) }
    }

    @Test fun markdown() {
        val h = markdownBlock("## The **plan** ##")
        assertEquals(listOf("The plan", "2"), listOf(h.text, "${h.heading}"))
        val item = markdownBlock("  - **Eat** well")
        assertEquals(listOf("•", "Eat well", "1"), listOf(item.marker, item.text, "${item.indent}"))
        assertEquals(listOf(0..2), item.bold)
        assertEquals("3.", markdownBlock("3. x").marker)
        assertEquals("2 ** 3 ** 4 #x", markdownBlock("2 ** 3 ** 4 #x").text)
    }

    private fun refusal(start: ByteArray, ending: String) = assertThrows(Refused::class.java) { typeOf(start, ending) }.why

    @Test fun types() {
        val old = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0, 0)
        assertEquals(Refusal.OLD_WORD, refusal(old, "doc"))
        assertEquals(Refusal.OLD_EXCEL, refusal(old, "xls"))
        assertEquals(Refusal.PASSWORD, refusal(old, "docx"))
        assertEquals(Refusal.UNKNOWN, refusal(ByteArray(500) { (it % 7).toByte() }, "txt"))
        assertEquals(Refusal.UNKNOWN, refusal("{\\rtf1".toByteArray(), "txt"))
        assertEquals(Refusal.UNKNOWN, refusal(zip("a" to "b"), "zip"))
        assertEquals("docx", typeOf(zip("a" to "b"), "docx"))
        assertEquals("pdf", typeOf("%PDF-1.4".toByteArray(), "txt"))
        assertEquals("md", typeOf("# hi".toByteArray(), "md"))
        assertEquals("txt", typeOf(ByteArray(0), ""))
        assertEquals("txt", typeOf("a\tb\u001B[0m\r\n".toByteArray(), "log"))
        assertEquals("txt", typeOf("hello there".toByteArray(Charsets.UTF_16LE), "txt"))
    }

    @Test fun findsWordsInAnyCase() {
        assertEquals(4, "The ZEBRA, a zebra".find("zebra", 0))
        assertEquals(13, "The ZEBRA, a zebra".find("Zebra", 5))
        assertEquals(1, "«ПРИВЕТ»".find("привет", 0))
        assertEquals(-1, "zebr".find("zebra", 0))
        assertEquals(-1, "zebra".find("zebra", 9))
    }
}
