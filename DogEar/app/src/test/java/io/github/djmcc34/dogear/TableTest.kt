package io.github.djmcc34.dogear

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TableTest {
    private class Table(text: String) {
        val lines = text.removeSuffix("\n").split('\n')
        val head = tableHead(lines[0])
        val rows = lines.drop(1).map(::tableRow)
        fun at(address: String) = address(address)!!.let { (row, column) -> rows.getOrNull(row!!)?.find { it.column == column } }
        fun texts() = rows.map { r -> r.map { it.text } }
    }

    private fun sheet(file: ByteArray, index: Int = 0, limit: Long = 1L shl 24) =
        Table(ByteArrayOutputStream().also { Excel(Parts({ ByteArrayInputStream(file) }, limit)).convert(index, it) }.toString("UTF-8"))

    private fun csv(text: ByteArray, encoding: String = "") =
        Table(ByteArrayOutputStream().also { convertCsv(ByteArrayInputStream(text), encoding, it) }.toString("UTF-8"))

    private fun csv(text: String) = csv(text.toByteArray())

    private fun book(cells: String, vararg more: Pair<String, String>, styles: String = "", texts: String = "", workbook: String = "", before: String = "") = zip(
        "xl/worksheets/sheet1.xml" to "<worksheet>$before<sheetData>$cells</sheetData></worksheet>",
        "xl/workbook.xml" to "<workbook xmlns:r=\"r\">$workbook<sheets><sheet name=\"One\" sheetId=\"7\" r:id=\"rId1\"/></sheets></workbook>",
        "xl/_rels/workbook.xml.rels" to "<Relationships><Relationship Id=\"rId1\" Type=\"x/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
        "xl/styles.xml" to "<styleSheet>$styles</styleSheet>",
        "xl/sharedStrings.xml" to "<sst>$texts</sst>",
        *more,
    )

    private fun sample(name: String) = javaClass.getResource("/$name")!!.readBytes()

    /** excel.xlsx was made by Excel, and excel.tsv is what Excel itself showed in its cells. */
    @Test fun showsWhatExcelShows() {
        val sheets = List(3) { sheet(sample("excel.xlsx"), it) }
        val wrong = sample("excel.tsv").decodeToString().trimEnd('\r', '\n').lines().mapNotNull { line ->
            val (index, row, column, text, formula) = line.trimEnd('\r').split('\t')
            val cell = sheets[index.toInt()].rows.getOrNull(row.toInt())?.find { it.column == column.toInt() }
            val format = sheets[index.toInt()].rows[row.toInt()].first().text
            val shown = cell?.text.orEmpty().replace("\n", "\\n")
            // Excel fills a cell with # when it can't show a date; here the plain number is shown.
            if (text.startsWith("###")) return@mapNotNull null
            // Excel shows -0 for a fraction that is rounded to nothing, and 000.0E+0 for zero; here it is 0 and 0.0E+0.
            if (index == "0" && columnName(column.toInt()) + (row.toInt() + 1) in listOf("B10", "J11", "J12", "J13")) return@mapNotNull null
            if (shown.replace(" ", "") == text.replace(" ", "") && cell?.formula.orEmpty() == formula) null else "$format, ${columnName(column.toInt())}${row.toInt() + 1}: Excel '$text' $formula, here '$shown' ${cell?.formula}"
        }
        assertEquals("", wrong.joinToString("\n"))
        assertEquals(listOf("Formats", "Budget & plan", "Leer"), sheets[1].head.sheets)
        assertEquals(1 to 2, sheets[1].head.run { frozenRows to frozenColumns })
        assertEquals("441.8975", sheets[1].at("C4")!!.exact)
        assertTrue(sheets[2].rows.all { it.isEmpty() })
    }

    @Test fun cellsOfEveryKind() {
        val t = sheet(book(
            "<row r=\"2\"><c r=\"B2\" t=\"s\"><v>0</v></c><c r=\"D2\" t=\"b\"><v>1</v></c><c t=\"e\"><v>#N/A</v></c></row>" +
                "<row><c t=\"inlineStr\"><is><r><t>a</t></r><r><t>b</t></r></is></c><c><f>B2</f></c><c s=\"1\"><v>45658</v></c><c s=\"9\"/></row>",
            texts = "<si><r><t>Grü</t></r><r><t>ße</t></r><rPh><t>no</t></rPh></si>",
            styles = "<cellStyleXfs><xf numFmtId=\"9\"/></cellStyleXfs><cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"14\"/></cellXfs>",
        ))
        assertEquals(listOf(emptyList(), listOf("Grüße", "TRUE", "#N/A"), listOf("ab", "", "1/1/2025")), t.texts())
        assertEquals(listOf(1, 3, 4), t.rows[1].map { it.column })
        assertEquals(Holds.NO_RESULT, t.at("B3")!!.holds)
        assertEquals("=B2", t.at("B3")!!.formula)
        assertNull(t.at("D3"))
    }

    @Test fun datesFrom1904() {
        val file = book("<row><c s=\"0\"><v>0</v></c></row>", styles = "<cellXfs><xf numFmtId=\"14\"/></cellXfs>", workbook = "<workbookPr date1904=\"1\"/>")
        assertEquals("1/1/1904", sheet(file).at("A1")!!.text)
    }

    @Test fun chartsAndPicturesAreMentioned() {
        val link = "<Relationships><Relationship Id=\"a\" Type=\"http://x/drawing\" Target=\"../drawings/drawing1.xml\"/></Relationships>"
        assertTrue(sheet(book("", "xl/worksheets/_rels/sheet1.xml.rels" to link)).head.pictures)
        assertFalse(sheet(book("", "xl/worksheets/_rels/sheet1.xml.rels" to link.replace("drawing\"", "vmlDrawing\""))).head.pictures)
    }

    @Test fun filesWithTricks() {
        assertThrows(Damaged::class.java) { sheet(book("", "xl/sharedStrings2.xml" to "<!DOCTYPE a [<!ENTITY e \"x\">]><sst><si><t>&e;</t></si></sst>")) }
        assertThrows(TooLarge::class.java) { sheet(book("", "xl/media/a" to " ".repeat(1 shl 20)), limit = 1L shl 19) }
        // One long text, shown again and again.
        val cells = (1..400).joinToString("") { "<c t=\"s\"><v>0</v></c>" }
        assertThrows(TooLarge::class.java) { sheet(book("<row>$cells</row>", texts = "<si><t>${"x".repeat(30_000)}</t></si>")) }
        assertThrows(Damaged::class.java) { sheet(book("<row r=\"9999999\"><c><v>1</v></c></row>")) }
        assertThrows(Damaged::class.java) { sheet(book("<row r=\"0\"><c><v>1</v></c></row>")) }
        assertThrows(Damaged::class.java) { sheet(zip("a" to "b")) }
    }

    @Test fun formulasMoveAlong() {
        assertEquals("B3*\$A\$1+LOG10(C\$2)", moved("A2*\$A\$1+LOG10(B\$2)", 1, 1))
        assertEquals("'A1 b'!B2&\"A1\"&Rate_A1", moved("'A1 b'!A1&\"A1\"&Rate_A1", 1, 1))
        assertEquals("#REF!", moved("A1", 0, -1))
    }

    @Test fun decimals() {
        fun shown(s: String) = Decimal.parse(s)?.toString()
        assertEquals(listOf("441.8975", "-0.001", "100000", "0", "0", "1.5E-30", "2", null, null, null),
            listOf("441.89749999999998", "-1E-3", "1e5", "-0.00", "0E9", "1.5E-30", "1.9999999999999999", "1E999999999", "abc", "").map(::shown))
        assertEquals("10.00", CellFormat("0.00").number(Decimal.parse("9.995")!!))
        assertEquals("0.1", Decimal.parse("0.05")!!.rounded(1).toString())
        assertEquals("0", Decimal.parse("0.04")!!.rounded(1).toString())
    }

    @Test fun addresses() {
        assertEquals(3 to 2, address("c4"))
        assertEquals(null to 27, address("AB"))
        assertEquals(11 to null, address(" 12 "))
        assertNull(address("C0"))
        assertNull(address("hello!"))
        for (i in listOf(0, 25, 26, 701, 702, 16383)) assertEquals(i, address(columnName(i))!!.second)
        assertEquals("XFD", columnName(16383))
    }

    @Test fun csvFiles() {
        assertEquals(listOf(listOf("a", "b, \"c\"\nd", "3"), listOf("x")), csv("a,\"b, \"\"c\"\"\nd\",3\r\nx,,\r\n").texts().filter { it.isNotEmpty() })
        assertEquals(listOf(listOf("Preis", "1,50"), listOf("Größe", "2,75")), csv("Preis;1,50\nGröße;2,75\n").texts().filter { it.isNotEmpty() })
        assertEquals(listOf(listOf("a", "b")), csv("sep=;\r\na;b").texts())
        assertEquals(listOf(listOf("a", "b")), csv("\uFEFFa\tb").texts())
        assertEquals(listOf(listOf("Größe", "1")), csv("Größe,1".toByteArray(Charsets.UTF_16LE), "UTF-16LE").texts())
        val t = csv("name,when\nAnn,2026-01-05\n\n5 apples,-3.5%")
        assertEquals(Holds.NUMBER, t.at("B2")!!.holds)
        assertEquals(Holds.TEXT, t.at("A4")!!.holds)
        assertEquals(Holds.NUMBER, t.at("B4")!!.holds)
    }

    @Test fun csvWithAQuoteThatNeverEnds() {
        val rows = csv("a,\"b\n" + "1,2\n".repeat(60_000)).rows
        assertTrue(rows.size > 20_000)
    }

    /** The first rows of a large table are there while the rest is still being written. */
    @Test fun readsATableThatStillGrows() {
        val file = File.createTempFile("table", null)
        val seen = CountDownLatch(1)
        try {
            Lines(file, "UTF-8", Int.MAX_VALUE).use { lines ->
                val writer = thread {
                    file.outputStream().use { out ->
                        val table = TableWriter(out)
                        table.head(TableHead(listOf("a"), 1, 1, pictures = false, chart = false))
                        for (i in 0 until 5000) {
                            table.cell(i, 0, Holds.NUMBER, "$i ä")
                            if (i == 1000) assertTrue(seen.await(10, TimeUnit.SECONDS))
                        }
                        table.end()
                    }
                }
                lines.read(growing = { writer.isAlive }) { if (lines.count > 500) seen.countDown() }
                assertTrue(lines.complete)
                assertEquals(5001, lines.count)
                assertEquals("4999 ä", tableRow(lines.line(5000)).single().text)
            }
        } finally {
            file.delete()
        }
    }
}
