package io.github.djmcc34.dogear

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val W = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:r=\"r\" xmlns:a=\"a\" xmlns:mc=\"mc\""

fun zip(vararg parts: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
    ZipOutputStream(out).use { z ->
        for ((name, content) in parts) {
            z.putNextEntry(ZipEntry(name))
            z.write(content.toByteArray())
        }
    }
}.toByteArray()

class WordTest {
    private fun convert(file: ByteArray, limit: Long = 1L shl 24) = ByteArrayOutputStream()
        .also { Word(Parts({ ByteArrayInputStream(file) }, limit)).convert(it) }
        .toString("UTF-8").trimEnd('\n').split('\n').map(::wordBlock)

    private fun body(xml: String, vararg more: Pair<String, String>) =
        convert(zip("word/document.xml" to "<w:document $W><w:body>$xml</w:body></w:document>", *more))

    private fun sample(name: String) = javaClass.getResource("/$name")!!.readBytes()
    private fun Block.bolds() = bold.map { text.substring(it) }
    private fun Block.italics() = italic.map { text.substring(it) }

    /** The same document, saved by two different programs. */
    @Test fun genuineFiles() {
        for (name in listOf("pandoc.docx", "libreoffice.docx")) {
            val all = convert(sample(name)).filter { it.text.isNotBlank() || it.cells.isNotEmpty() }
            fun find(text: String) = all.first { text in it.text }
            assertEquals(name, listOf("Getting there", "Times", "Money"), all.filter { it.heading > 0 }.map { it.text }.filter { it != "Spring trip" })
            assertTrue(find("Times").heading < find("Money").heading)
            val dear = find("Dear")
            assertTrue(name, dear.text.replace('\n', ' ').endsWith("class 4B goes to the lighthouse. Größe, naïve, Привет, שלום."))
            // LibreOffice itself lost the bold of the second word when it saved this.
            assertEquals(if (name == "pandoc.docx") listOf("parents", "lighthouse") else listOf("parents"), dear.bolds())
            assertEquals(listOf("Friday", "lighthouse"), dear.italics())
            val list = all.filter { it.marker.isNotEmpty() }
            assertEquals(name, listOf("•", "•", "•", "•", "•", "1.", "2.", "3."), list.map { it.marker }.filter { !it.startsWith("a") && !it.startsWith("b") })
            assertEquals(name, listOf("a.", "b."), list.map { it.marker }.filter { it.startsWith("a") || it.startsWith("b") })
            assertTrue(find("sandwich").indent > find("jacket").indent)
            val rows = all.filter { it.cells.isNotEmpty() }
            assertEquals(name, listOf(listOf("What", "When"), listOf("Leave", "8:15"), listOf("Back", "15:40")), rows.map { r -> r.cells.map { it.text } })
            assertEquals(listOf("8:15"), rows[1].cells[1].bolds())
        }
        val picture = convert(sample("pandoc.docx")).single { it.picture != null }
        val out = ByteArrayOutputStream()
        extract(Parts({ sample("pandoc.docx").inputStream() }), picture.picture!!, out)
        assertEquals("png", typeOf(out.toByteArray(), ""))
    }

    @Test fun runsTabsAndBreaks() {
        val b = body("<w:p><w:r><w:rPr><w:b/></w:rPr><w:t>A</w:t><w:tab/><w:t>B</w:t></w:r><w:r><w:rPr><w:b w:val=\"0\"/><w:i/></w:rPr><w:br/><w:t>C</w:t></w:r></w:p>").single()
        assertEquals("A\tB\nC", b.text)
        assertEquals(listOf("A\tB"), b.bolds())
        assertEquals(listOf("\nC"), b.italics())
    }

    @Test fun onlyTheFinalVersionIsShown() {
        val b = body(
            "<w:p><w:pPr><w:rPr><w:b/></w:rPr></w:pPr><w:del><w:r><w:delText>old</w:delText></w:r></w:del><w:ins><w:r><w:t>new</w:t></w:r></w:ins>" +
                "<w:moveFrom><w:r><w:t>moved</w:t></w:r></w:moveFrom><w:r><w:rPr><w:vanish/></w:rPr><w:t>secret</w:t></w:r>" +
                "<w:r><w:instrText>PAGE</w:instrText></w:r><w:r><w:rPr><w:rPrChange><w:rPr><w:b/></w:rPr></w:rPrChange></w:rPr><w:t>!</w:t></w:r></w:p>",
        ).single()
        assertEquals("new!", b.text)
        assertTrue(b.bold.isEmpty())
    }

    @Test fun picturesAndWhatCantBeShown() {
        val all = body(
            "<w:p><w:r><w:t>Look</w:t></w:r><w:r><w:drawing><w:docPr descr=\"The\tmap\"/><a:blip r:embed=\"r1\"/></w:drawing></w:r></w:p>" +
                "<w:p><w:r><mc:AlternateContent><mc:Choice><w:drawing><w:txbxContent><w:p><w:r><w:t>in a box</w:t></w:r></w:p></w:txbxContent></w:drawing></mc:Choice>" +
                "<mc:Fallback><w:pict><w:t>twice</w:t></w:pict></mc:Fallback></mc:AlternateContent></w:r></w:p>" +
                "<w:p><w:r><w:drawing><a:chart/></w:drawing></w:r></w:p><w:p><w:r><w:drawing><a:blip r:link=\"r2\"/></w:drawing></w:r></w:p>",
            "word/_rels/document.xml.rels" to "<Relationships><Relationship Id=\"r1\" Target=\"media/a.png\"/><Relationship Id=\"r2\" Target=\"http://x/y.png\" TargetMode=\"External\"/></Relationships>",
        ).filter { it.text.isNotBlank() || it.missing != null }
        assertEquals(listOf("Look", "The map"), all.filter { it.missing == null }.map { it.text })
        assertEquals("word/media/a.png", all[1].picture)
        assertEquals(listOf(Missing.TEXT_BOX, Missing.CHART, Missing.DRAWING), all.mapNotNull { it.missing })
    }

    @Test fun mergedAndNestedTables() {
        val rows = body(
            "<w:tbl><w:tblGrid><w:gridCol w:w=\"100\"/><w:gridCol w:w=\"200\"/><w:gridCol w:w=\"300\"/></w:tblGrid><w:tr>" +
                "<w:tc><w:tcPr><w:gridSpan w:val=\"2\"/></w:tcPr><w:p><w:r><w:t>wide</w:t></w:r></w:p><w:p><w:r><w:t>two</w:t></w:r></w:p></w:tc>" +
                "<w:tc><w:tbl><w:tr><w:tc><w:p><w:r><w:t>in</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>side</w:t></w:r></w:p></w:tc></w:tr></w:tbl><w:p/></w:tc></w:tr></w:tbl>",
        )
        assertEquals(listOf(300, 300), rows.single().widths)
        assertEquals(listOf("wide\ntwo", "in\nside"), rows.single().cells.map { it.text })
    }

    @Test fun numberedLists() {
        val numbering = "<w:numbering $W><w:abstractNum w:abstractNumId=\"5\">" +
            "<w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/><w:numFmt w:val=\"upperRoman\"/><w:lvlText w:val=\"%1.\"/></w:lvl>" +
            "<w:lvl w:ilvl=\"1\"><w:start w:val=\"1\"/><w:numFmt w:val=\"lowerLetter\"/><w:lvlText w:val=\"%1%2)\"/></w:lvl></w:abstractNum>" +
            "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"5\"/></w:num>" +
            "<w:num w:numId=\"2\"><w:abstractNumId w:val=\"5\"/><w:lvlOverride w:ilvl=\"0\"><w:startOverride w:val=\"9\"/></w:lvlOverride></w:num></w:numbering>"
        fun item(num: Int, level: Int) =
            "<w:p><w:pPr><w:numPr><w:ilvl w:val=\"$level\"/><w:numId w:val=\"$num\"/></w:numPr></w:pPr><w:r><w:t>x</w:t></w:r></w:p>"
        val all = body(item(1, 0) + item(1, 1) + item(1, 1) + item(1, 0) + item(1, 1) + item(2, 0) + item(0, 0), "word/numbering.xml" to numbering)
        assertEquals(listOf("I.", "Ia)", "Ib)", "II.", "IIa)", "IX.", ""), all.map { it.marker })
        assertEquals("mcmxciv", numeral(1994, "lowerRoman"))
        assertEquals("AB", listOf(1, 2).joinToString("") { numeral(it, "upperLetter") })
        assertEquals("aa", numeral(27, "lowerLetter"))
    }

    @Test fun longParagraphsAreCutAndLoseNothing() {
        val text = "word ".repeat(5000).trim()
        val all = body("<w:p><w:r><w:t>$text</w:t></w:r></w:p>")
        assertTrue(all.all { it.text.length < 4100 })
        assertEquals(text, all.joinToString("") { it.text })
    }

    @Test fun tricksAreRefused() {
        val evil = "<!DOCTYPE d [<!ENTITY e SYSTEM \"file:///etc/hosts\">]><w:document $W><w:body><w:p><w:r><w:t>&e;</w:t></w:r></w:p></w:body></w:document>"
        assertThrows(Damaged::class.java) { convert(zip("word/document.xml" to evil)) }
        val zeros = zip("word/media/a" to "0".repeat(3_000_000), "word/document.xml" to "<w:document $W/>")
        assertTrue(zeros.size < 10_000)
        assertThrows(TooLarge::class.java) { convert(zeros, 1_000_000) }
        val deep = "<w:tbl>".repeat(1000)
        assertThrows(Damaged::class.java) { convert(zip("word/document.xml" to "<w:document $W>$deep")) }
    }

    @Test fun damagedFiles() {
        assertThrows(Damaged::class.java) { convert(zip("xl/workbook.xml" to "<a/>")) }
        assertThrows(Damaged::class.java) { convert(zip("word/document.xml" to "<w:document $W><w:body>")) }
        val whole = sample("pandoc.docx")
        for (n in listOf(0, 10, 500, whole.size / 2)) try {
            convert(whole.copyOf(n))
        } catch (_: java.io.IOException) { // that is how every reader of damaged files ends
        }
        assertFalse(wordBlock("P\tx").text.isEmpty())
        assertEquals(0, wordBlock("P\tx\ty\t\tz").heading)
    }
}
