package io.github.djmcc34.dogear

import java.io.BufferedWriter
import java.io.InputStream
import java.io.OutputStream

/** As many as Excel has. */
const val MOST_COLUMNS = 16_384
private const val MOST_ROWS = 1_048_576
private const val MOST_TABLE = 200L shl 20
private const val MOST_ROW = 4 shl 20
private const val PART = '\u0001'
private const val HINT = "sep="

/** What a cell holds: that decides how it is shown. [NO_RESULT] is a formula that was saved without its result. */
enum class Holds { TEXT, NUMBER, OTHER, NO_RESULT }

/** A cell as it is shown, with its exact value when that is something else. */
class Cell(val column: Int, val holds: Holds, val text: String, val exact: String, val formula: String)

/** The first line of a table: the names of all sheets, what stays put, and what can't be shown. */
class TableHead(val sheets: List<String>, val frozenRows: Int, val frozenColumns: Int, val pictures: Boolean, val chart: Boolean)

/**
 * A table as lines of text, for [Lines]: first the [TableHead], then a line for every row. So a table of any size can be shown, and
 * its beginning already while the rest is still being read.
 */
class TableWriter(to: OutputStream) {
    private val out: BufferedWriter = to.bufferedWriter()
    private var row = 0
    private var inRow = 0
    private var written = 0L

    fun head(head: TableHead) {
        val marks = listOf(head.frozenRows, head.frozenColumns, if (head.pictures) 1 else 0, if (head.chart) 1 else 0)
        put(marks.joinToString("\t", postfix = "\t") + head.sheets.joinToString("\t") { it.clean() })
        put("\n")
    }

    /** Rows and columns come in their order, and empty cells don't come at all. */
    fun cell(row: Int, column: Int, holds: Holds, text: String, exact: String = "", formula: String = "") {
        if (row < this.row || row >= MOST_ROWS || column !in 0 until MOST_COLUMNS) throw Damaged()
        while (this.row < row) {
            put("\n")
            inRow = 0
            if (++this.row % 100 == 0) out.flush() // someone is waiting for the first rows
        }
        val cell = buildString {
            if (inRow > 0) append('\t')
            append(column).append(PART).append(holds.ordinal).append(text.clean())
            if (exact.isNotEmpty() || formula.isNotEmpty()) append(PART).append(exact)
            if (formula.isNotEmpty()) append(PART).append(formula.clean())
        }
        inRow += cell.length
        // A small file can repeat a long text without end.
        if (inRow > MOST_ROW) throw TooLarge()
        put(cell)
    }

    fun end() {
        put("\n")
        out.flush()
    }

    private fun put(s: String) {
        written += s.length
        if (written > MOST_TABLE) throw TooLarge()
        out.write(s)
    }

    private fun String.clean() = if (none { it < ' ' }) this else buildString {
        for (c in this@clean.replace("\r\n", "\n")) append(when (c) {
            '\n', '\r' -> BREAK
            '\t' -> TAB
            in '\u0000'..'\u001F' -> ' '
            else -> c
        })
    }
}

private fun String.unclean() = replace(BREAK, '\n').replace(TAB, '\t')

fun tableHead(line: String): TableHead {
    val parts = line.split('\t')
    fun mark(i: Int) = parts.getOrNull(i)?.toIntOrNull() ?: 0
    return TableHead(parts.drop(4).map { it.unclean() }, mark(0), mark(1), mark(2) == 1, mark(3) == 1)
}

fun tableRow(line: String): List<Cell> = if (line.isEmpty()) emptyList() else line.split('\t').mapNotNull { cell ->
    val parts = cell.split(PART)
    val column = parts[0].toIntOrNull() ?: return@mapNotNull null
    val holds = parts.getOrNull(1)?.firstOrNull()?.let { Holds.entries.getOrNull(it - '0') } ?: return@mapNotNull null
    Cell(column, holds, parts[1].drop(1).unclean(), parts.getOrNull(2).orEmpty(), parts.getOrNull(3).orEmpty().unclean())
}

/** 0 is A, 26 is AA. */
fun columnName(column: Int): String = (if (column >= 26) columnName(column / 26 - 1) else "") + ('A' + column % 26)

/** Row and column of an address such as C4; either is null when it isn't in there. */
fun address(text: String): Pair<Int?, Int?>? {
    val m = Regex("\\$?([A-Za-z]{0,3})\\s*\\$?(\\d{0,7})").matchEntire(text.trim()) ?: return null
    val (letters, digits) = m.destructured
    if (letters.isEmpty() && digits.isEmpty()) return null
    val column = letters.uppercase().fold(0) { all, c -> all * 26 + (c - 'A' + 1) } - 1
    val row = digits.toIntOrNull()?.minus(1)
    if (row == -1) return null
    return row to column.takeIf { it >= 0 }
}

/** Turns a CSV file into a table. Values stay as they are in the file. */
fun convertCsv(from: InputStream, encoding: String, out: OutputStream, stopped: () -> Boolean = { false }) {
    val input = from.buffered(1 shl 16)
    input.mark(1 shl 16)
    val start = ByteArray(1 shl 16).let { bytes -> bytes.copyOf(input.fill(bytes)) }
    input.reset()
    val charset = charset(encoding.ifEmpty { encodingOf(start) })
    val beginning = start.toString(charset).removePrefix("\uFEFF")
    val mark = separator(beginning)
    val reader = input.reader(charset).buffered()
    val table = TableWriter(out)
    table.head(TableHead(listOf("CSV"), 1, 1, pictures = false, chart = false))
    val field = StringBuilder()
    var row = 0
    var column = 0
    var quoted = false
    fun close() {
        // shortcut: columns that Excel couldn't have either are left out, until someone needs them
        if (field.isNotBlank() && column < MOST_COLUMNS) field.toString().trim().let { table.cell(row, column, if (looksLikeNumber(it)) Holds.NUMBER else Holds.TEXT, it) }
        field.clear()
        column++
    }

    var c = reader.read()
    if (c == 0xFEFF) c = reader.read()
    if (beginning.startsWith(HINT, ignoreCase = true)) { // the first line only tells the separator
        while (c >= 0 && c != '\n'.code) c = reader.read()
        c = reader.read()
    }
    while (c >= 0) {
        val char = c.toChar()
        c = reader.read()
        when {
            quoted -> if (char != '"') {
                field.append(char)
                // A quote that is never closed would swallow the rest of the file.
                if (field.length >= 100_000) quoted = false
            } else if (c == '"'.code) {
                field.append('"')
                c = reader.read()
            } else quoted = false
            char == '"' && field.isBlank() -> {
                field.clear()
                quoted = true
            }
            char == mark -> close()
            char == '\n' || char == '\r' -> {
                if (char == '\r' && c == '\n'.code) c = reader.read()
                close()
                row++
                if (stopped()) throw Stopped()
                column = 0
            }
            else -> {
                field.append(char)
                if (field.length > MOST_ROW) throw TooLarge()
            }
        }
    }
    close()
    table.end()
}

/** Commas, semicolons, tabs or lines: the one that is equally often in the first rows. */
private fun separator(start: String): Char {
    if (start.startsWith(HINT, ignoreCase = true)) start.getOrNull(4)?.takeIf { it >= ' ' || it == '\t' }?.let { return it }
    val marks = ";\t|," // the comma last, as "1,50;2,75" has as many of both
    val rows = mutableListOf(IntArray(marks.length))
    var quoted = false
    for (c in start) {
        if (c == '"') quoted = !quoted
        if (quoted) continue
        if (c == '\n') {
            if (rows.size == 20) break
            rows += IntArray(marks.length)
        } else marks.indexOf(c).let { if (it >= 0) rows.last()[it]++ }
    }
    if (rows.size > 1) rows.removeAt(rows.size - 1) // cut off, or empty
    return marks[marks.indices.maxByOrNull { m -> if (rows[0][m] == 0) 0 else rows.count { it[m] == rows[0][m] } * 1000 + rows[0][m].coerceAtMost(999) } ?: 0]
}

private fun looksLikeNumber(s: String) = s.length < 30 && s.any { it in '0'..'9' } && s.all { it in '0'..'9' || it in ".,-+%$€£() " }
