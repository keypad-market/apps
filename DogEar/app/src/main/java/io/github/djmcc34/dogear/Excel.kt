package io.github.djmcc34.dogear

import java.io.OutputStream
import org.xml.sax.Attributes

private val WORKBOOK = Regex("xl/workbook\\d*\\.xml")
private val SHEET_LINKS = Regex("xl/(\\w+)/_rels/([^/]+)\\.rels")

/** Turns one sheet of an Excel file into a table (see [TableWriter]). Formulas are not calculated: the file has their results. */
class Excel(private val parts: Parts, private val shortDate: String = "m/d/yyyy") {
    private class Sheet(val name: String, val link: String)

    private val sheets = mutableListOf<Sheet>()
    private val links = HashMap<String, String>()
    private val withPictures = HashSet<String>()
    private val texts = ArrayList<String>()
    private val formats = HashMap<Int, String>()
    private val styles = ArrayList<Int>()
    private var date1904 = false

    fun convert(index: Int, to: OutputStream) {
        // The sheets often come before the texts in them, so the file is gone through twice.
        parts.each { name, content ->
            when {
                WORKBOOK.matches(name) -> content.xml(WorkbookReader())
                name.startsWith("xl/_rels/workbook") -> content.xml(LinkReader { _, id, target -> links[id] = target })
                name.startsWith("xl/sharedStrings") -> content.xml(TextReader())
                name.startsWith("xl/styles") -> content.xml(StyleReader())
                else -> SHEET_LINKS.matchEntire(name)?.let { m ->
                    content.xml(LinkReader { type, _, _ -> if (type.endsWith("/drawing")) withPictures += "xl/${m.groupValues[1]}/${m.groupValues[2]}" })
                }
            }
            false
        }
        val sheet = sheets.getOrNull(index) ?: sheets.firstOrNull() ?: throw Damaged()
        val target = links[sheet.link] ?: throw Damaged()
        val path = if (target.startsWith("/")) target.drop(1) else "xl/$target"
        val table = TableWriter(to)
        fun head(rows: Int, columns: Int, chart: Boolean) = table.head(TableHead(sheets.map { it.name }, rows, columns, path in withPictures && !chart, chart))
        var found = false
        if ("chartsheet" in path || "dialogsheet" in path) {
            head(1, 1, true)
            found = true
        } else parts.each { name, content ->
            if (name == path) {
                found = true
                content.xml(SheetReader(table) { rows, columns -> head(rows, columns, false) })
            }
            found
        }
        if (!found) throw Damaged()
        table.end()
    }

    private inner class WorkbookReader : Handler() {
        override fun start(name: String, a: Attributes) {
            if (name == "workbookPr") date1904 = a["date1904"].let { it == "1" || it == "true" }
            // "id" with a prefix is the link, "sheetId" only a number.
            if (name == "sheet") sheets += Sheet(a["name"].orEmpty(), a["id"].orEmpty())
        }
    }

    private class LinkReader(val found: (type: String, id: String, target: String) -> Unit) : Handler() {
        override fun start(name: String, a: Attributes) {
            if (name == "Relationship" && a["TargetMode"] != "External") found(a["Type"].orEmpty(), a["Id"].orEmpty(), a["Target"].orEmpty())
        }
    }

    /** Collects what is between the tags. */
    private abstract class Collector : Handler() {
        protected val text = StringBuilder()
        protected var collecting = false
        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (!collecting) return
            text.append(ch, start, length)
            if (text.length > 1 shl 20) throw TooLarge()
        }
    }

    /** The texts of all cells. How to pronounce Japanese words is in there too. */
    private inner class TextReader : Collector() {
        private var spoken = false
        private var room = Runtime.getRuntime().maxMemory() / 2

        override fun start(name: String, a: Attributes) {
            when (name) {
                "si" -> text.setLength(0)
                "rPh" -> spoken = true
                "t" -> collecting = !spoken
            }
        }

        override fun end(name: String) {
            when (name) {
                "t" -> collecting = false
                "rPh" -> spoken = false
                "si" -> {
                    room -= 64 + 2 * text.length
                    if (room < 0) throw TooLarge()
                    texts += unescaped(text.toString())
                }
            }
        }
    }

    private inner class StyleReader : Handler() {
        private var inCells = false
        override fun start(name: String, a: Attributes) {
            when (name) {
                "numFmt" -> formats[a["numFmtId"]?.toIntOrNull() ?: return] = a["formatCode"].orEmpty()
                "cellXfs" -> inCells = true // the others are the named styles
                "xf" -> if (inCells) styles += a["numFmtId"]?.toIntOrNull() ?: 0
            }
        }

        override fun end(name: String) {
            if (name == "cellXfs") inCells = false
        }
    }

    private class Shared(val row: Int, val column: Int, val formula: String)

    private inner class SheetReader(val table: TableWriter, val head: (rows: Int, columns: Int) -> Unit) : Collector() {
        private var frozenRows = 0
        private var frozenColumns = 0
        private var row = -1
        private var column = -1
        private var type = ""
        private var style = 0
        private var value: String? = null
        private var formula = ""
        private var hasFormula = false
        private var sharedId: String? = null
        private var spoken = false
        private val shared = HashMap<String, Shared>()
        private val ready = HashMap<Int, CellFormat>()

        override fun start(name: String, a: Attributes) {
            when (name) {
                "pane" -> if (a["state"]?.startsWith("frozen") == true) {
                    frozenRows = a["ySplit"]?.toDoubleOrNull()?.toInt() ?: 0
                    frozenColumns = a["xSplit"]?.toDoubleOrNull()?.toInt() ?: 0
                }
                "sheetData" -> head(frozenRows.coerceAtLeast(1), frozenColumns.coerceAtLeast(1))
                "row" -> {
                    row = a.getValue("", "r")?.toIntOrNull()?.minus(1) ?: (row + 1)
                    column = -1
                }
                "c" -> {
                    // There can be a million cells: this is the fast way to an attribute, and to a column.
                    column = a.getValue("", "r")?.let(::columnOf) ?: (column + 1)
                    type = a.getValue("", "t") ?: "n"
                    style = a.getValue("", "s")?.toIntOrNull() ?: 0
                    value = null
                    formula = ""
                    hasFormula = false
                    sharedId = null
                    text.setLength(0)
                }
                "f" -> {
                    hasFormula = true
                    sharedId = if (a["t"] == "shared") a["si"] else null
                    collect()
                }
                "v" -> collect()
                "rPh" -> spoken = true
                "t" -> collecting = !spoken // a text in the cell itself can have several parts
            }
        }

        private fun collect() {
            text.setLength(0)
            collecting = true
        }

        override fun end(name: String) {
            when (name) {
                "f" -> {
                    collecting = false
                    formula = text.toString()
                    text.setLength(0)
                    val id = sharedId ?: return
                    if (formula.isNotEmpty()) shared[id] = Shared(row, column, formula)
                    else shared[id]?.let { formula = moved(it.formula, row - it.row, column - it.column) }
                }
                "v" -> {
                    collecting = false
                    value = text.toString()
                }
                "t" -> collecting = false
                "rPh" -> spoken = false
                "is" -> value = unescaped(text.toString())
                "c" -> cell()
            }
        }

        private fun cell() {
            val shownFormula = if (formula.isEmpty()) "" else "=$formula"
            val raw = value
            if (raw == null || raw.isEmpty() && type != "str") {
                if (hasFormula) table.cell(row, column, Holds.NO_RESULT, "", "", shownFormula)
                return
            }
            fun text(s: String) {
                val shown = format().text(s)
                if (shown.isNotEmpty() || shownFormula.isNotEmpty()) table.cell(row, column, Holds.TEXT, shown, "", shownFormula)
            }
            when (type) {
                "s" -> text(texts.getOrNull(raw.trim().toIntOrNull() ?: -1) ?: throw Damaged())
                "str" -> text(unescaped(raw))
                "inlineStr" -> text(raw)
                "b" -> table.cell(row, column, Holds.OTHER, if (raw.trim() == "1" || raw.trim() == "true") "TRUE" else "FALSE", "", shownFormula)
                "e", "d" -> table.cell(row, column, Holds.OTHER, raw, "", shownFormula)
                else -> {
                    val number = Decimal.parse(raw.trim()) ?: throw Damaged()
                    val format = format()
                    val shown = format.number(number)
                    val exact = if (format.isDate(number)) "" else number.toString()
                    table.cell(row, column, Holds.NUMBER, shown, if (exact == shown) "" else exact, shownFormula)
                }
            }
        }

        private fun format() = ready.getOrPut(style) {
            val id = styles.getOrNull(style) ?: 0
            CellFormat(formats[id] ?: builtInFormat(id), date1904, shortDate)
        }
    }
}

/** The column of an address such as C4. */
private fun columnOf(address: String): Int? {
    var column = 0
    for (c in address) {
        if (c !in 'A'..'Z' || column > MOST_COLUMNS) break
        column = column * 26 + (c - 'A' + 1)
    }
    return if (column == 0) null else column - 1
}

private val ESCAPED = Regex("_x([0-9A-Fa-f]{4})_")

/** Office writes letters that XML can't have as _x000D_. */
private fun unescaped(s: String) = if ("_x" !in s) s else ESCAPED.replace(s) { it.groupValues[1].toInt(16).toChar().toString() }

private val REFERENCE = Regex("\"[^\"]*\"|'[^']*'|(?<![A-Za-z0-9_.\$])(\\$?)([A-Z]{1,3})(\\$?)([0-9]{1,7})(?![A-Za-z0-9_(.!])")

/** Formulas that were filled down are saved once; in the other cells their addresses move along, except behind a $. */
fun moved(formula: String, rows: Int, columns: Int): String = REFERENCE.replace(formula) { m ->
    val (fixedColumn, letters, fixedRow, digits) = m.destructured
    if (letters.isEmpty()) return@replace m.value // a text or the name of a sheet
    val (row, column) = address(letters + digits) ?: return@replace m.value
    val toColumn = (column ?: 0) + if (fixedColumn.isEmpty()) columns else 0
    val toRow = (row ?: 0) + if (fixedRow.isEmpty()) rows else 0
    if (toColumn !in 0 until MOST_COLUMNS || toRow < 0) "#REF!" else "$fixedColumn${columnName(toColumn)}$fixedRow${toRow + 1}"
}
