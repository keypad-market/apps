package io.github.djmcc34.dogear

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.ask
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.tell
import io.github.djmcc34.shared.turned
import io.github.djmcc34.shared.write
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** Text sizes, as a share of the longer side of the screen. */
private val SIZES = listOf(0.042f, 0.05f, 0.06f, 0.075f)
private val LINE = Color.rgb(205, 210, 217)

/**
 * Shows a sheet of an Excel file, or a CSV file. The first row and column stay on the screen, or more when the file says so.
 * In the [Book], page is the sheet, top the row and left the column.
 */
class TableReader(
    context: Context, private val settings: SharedPreferences,
    private val save: () -> Unit, private val turn: () -> Unit, private val close: (error: Int?) -> Unit,
) : View(context) {
    private var book: Book? = null
    private lateinit var file: File
    private lateinit var converted: (sheet: Int) -> File
    private var link: Link? = null
    private var lines: Lines? = null
    private var part: File? = null
    private var head: TableHead? = null
    private var placed = false
    private var moved = false

    private var row = 0
    private var column = 0
    /** The first row and column behind the ones that stay. */
    private var top = 0
    private var left = 0
    /** Where each sheet was left. */
    private val places = HashMap<Int, Pair<Int, Int>>()
    /** Of the columns seen so far. They only grow, so nothing jumps back and forth. */
    private val widths = ArrayList<Float>()
    private val measured = HashSet<Int>()
    private val recent = HashMap<Int, List<Cell>>()

    private var query = ""
    private var searching: Any? = null

    private val night get() = settings.getBoolean("night", false)
    private val sideways get() = settings.getBoolean("sideways", false)
    val wantsSideways get() = lines != null && sideways
    private val sizeIndex get() = settings.getInt("tableTextSize", 0).coerceIn(SIZES.indices)

    private val fill = Paint()
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val bar get() = maxOf(width, height) * 0.075f
    private val paperHeight get() = height - 2 * bar
    private val size get() = maxOf(width, height) * SIZES[sizeIndex]
    private val inner get() = size * 0.4f
    private val rowHeight get() = size * 1.65f
    /** Without the line with the [TableHead]. */
    private val rows get() = maxOf(0, (lines?.count ?: 0) - 1)

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    // === SECTION: Opening ===

    fun open(book: Book, file: File, converted: (sheet: Int) -> File) {
        stop()
        this.book = book
        this.file = file
        this.converted = converted
        places[book.page] = book.top.toInt() to book.left.toInt()
        load(book.page)
    }

    private fun load(sheet: Int) {
        val book = book ?: return
        clear()
        book.page = sheet
        val ready = converted(sheet)
        if (ready.exists()) return read(ready) { false }
        val part = try {
            File.createTempFile("table", ".part", context.cacheDir)
        } catch (_: IOException) {
            return close(R.string.no_space_table)
        }
        this.part = part
        var busy = true
        link = serve(context, { binder ->
            give(file, part) { from, to ->
                binder.call(TABLE, {
                    it.writeFileDescriptor(from.fileDescriptor)
                    it.writeFileDescriptor(to.fileDescriptor)
                    it.writeInt(if (book.type == "csv") -1 else sheet)
                    it.writeString(book.encoding)
                }) {}
            }
            if (!part.renameTo(ready)) throw IOException()
        }, { close(if (it is UnsupportedOperationException) R.string.too_large else R.string.broken) }) { busy = false }
        read(part) { busy }
    }

    /** Shows what is there while the other process still writes the rest. */
    private fun read(from: File, growing: () -> Boolean) {
        val mine = try {
            Lines(from, "UTF-8", Int.MAX_VALUE)
        } catch (_: IOException) {
            return close(R.string.broken)
        }
        lines = mine
        turn()
        invalidate()
        thread {
            try {
                mine.read({ lines != mine }, growing) { post { if (lines == mine) grown() } }
            } catch (_: IOException) { // closed
            }
        }
    }

    private fun grown() {
        val (book, lines) = (book ?: return) to (lines ?: return)
        if (head == null && lines.count > 0) {
            val head = tableHead(lines.line(0))
            this.head = head
            if (book.page >= head.sheets.size) book.page = 0 // that is what the file shows then
            book.pages = head.sheets.size.coerceAtLeast(1)
            save()
            if (head.pictures) Toast.makeText(context, R.string.table_pictures, Toast.LENGTH_LONG).show()
        }
        val (toRow, toColumn) = places[book.page] ?: (0 to 0)
        if (!placed && width > 0 && head != null && (rows > toRow || lines.complete)) {
            placed = true
            go(toRow, toColumn)
        }
        invalidate()
    }

    private fun clear() {
        link?.close()
        link = null
        lines?.close()
        lines = null
        part?.delete()
        part = null
        head = null
        placed = false
        searching = null
        row = 0
        column = 0
        top = 0
        left = 0
        measureAgain()
        recent.clear()
    }

    fun stop() {
        clear()
        places.clear()
        query = ""
        book = null
    }

    // === SECTION: Rows and columns ===

    private fun cells(row: Int): List<Cell> = recent[row] ?: tableRow(lines?.line(row + 1).orEmpty()).also {
        if (recent.size > 300) recent.clear()
        recent[row] = it
    }

    private fun measureAgain() {
        widths.clear()
        measured.clear()
    }

    private fun shown(cell: Cell) = if (cell.holds == Holds.NO_RESULT) context.getString(R.string.no_result) else cell.text.replace('\n', ' ')

    /** Makes the columns wide enough for a row, but never wider than a good part of the screen. */
    private fun measure(row: Int) {
        if (row !in 0 until rows || !measured.add(row)) return
        label.textSize = size
        for (c in cells(row)) {
            while (widths.size <= c.column) widths += size * 2
            // No more letters than could fit anyway.
            widths[c.column] = maxOf(widths[c.column], minOf(label.measureText(shown(c).take(100)) + 2 * inner + 1, width * 0.45f))
        }
    }

    private fun wide(columns: IntRange): Float {
        var sum = 0f
        for (c in columns) sum += widths.getOrElse(c) { size * 2 }
        return sum
    }

    private fun frozenRows() = (head?.frozenRows ?: 1).coerceAtMost((paperHeight / 2 / rowHeight).toInt().coerceAtLeast(1))

    private fun frozenColumns(): Int {
        var n = (head?.frozenColumns ?: 1).coerceAtMost(widths.size)
        while (n > 1 && wide(0 until n) > width * 0.6f) n--
        return n
    }

    private fun shownRows() = (paperHeight / rowHeight).toInt() - frozenRows()

    /** Whether all columns from [left] up to [column] fit next to the ones that stay. */
    private fun fits(left: Int, column: Int) = wide(0 until frozenColumns()) + wide(left..column) <= width + 1

    /** Keeps the chosen cell inside the table and on the screen. */
    private fun settle() {
        if (rows == 0) return
        row = row.coerceIn(0, rows - 1)
        for (i in 0 until minOf(64, rows)) measure(i)
        val stay = frozenRows()
        val shown = shownRows().coerceAtLeast(1)
        if (row >= stay) top = top.coerceIn(row - shown + 1, row)
        top = top.coerceAtMost(rows - shown).coerceAtLeast(stay)
        for (i in top until top + shown + 1) measure(i)
        column = column.coerceIn(0, maxOf(0, widths.size - 1))
        val stayColumns = frozenColumns()
        if (column >= stayColumns) {
            left = left.coerceAtMost(column)
            while (left < column && !fits(left, column)) left++
        }
        left = left.coerceAtLeast(stayColumns)
    }

    // === SECTION: Moving ===

    private fun go(toRow: Int, toColumn: Int) {
        if (!placed) return
        row = toRow
        column = toColumn
        settle()
        book?.let {
            it.top = row.toFloat()
            it.left = column.toFloat()
            places[it.page] = row to column
        }
        moved = true
        invalidate()
    }

    private fun screenRight() {
        if (!placed) return
        var last = left
        while (last + 1 < widths.size && fits(left, last + 1)) last++
        if (last + 1 < widths.size) left = last + 1
        go(row, minOf(last + 1, widths.size - 1))
    }

    private fun screenLeft() {
        if (!placed) return
        val stay = frozenColumns()
        if (left <= stay) return go(row, 0)
        val last = left - 1
        left = last
        while (left > stay && fits(left - 1, last)) left--
        go(row, left)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val firstPress = event.repeatCount == 0
        if (book == null) return super.onKeyDown(keyCode, event)
        val screen = shownRows().coerceAtLeast(1)
        when (turned(keyCode, context)) {
            KeyEvent.KEYCODE_DPAD_UP -> go(row - 1, column)
            KeyEvent.KEYCODE_DPAD_DOWN -> go(row + 1, column)
            KeyEvent.KEYCODE_DPAD_LEFT -> go(row, column - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> go(row, column + 1)
            KeyEvent.KEYCODE_2 -> {
                top -= screen
                go(row - screen, column)
            }
            KeyEvent.KEYCODE_8 -> {
                top += screen
                go(row + screen, column)
            }
            KeyEvent.KEYCODE_4 -> screenLeft()
            KeyEvent.KEYCODE_6 -> screenRight()
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (firstPress) showCell()
            KeyEvent.KEYCODE_STAR -> if (firstPress && placed) {
                settings.edit().putInt("tableTextSize", (sizeIndex + 1) % SIZES.size).apply()
                again()
            }
            KeyEvent.KEYCODE_POUND -> if (firstPress) head?.sheets?.size?.let { if (it > 1) show((book!!.page + 1) % it) }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (firstPress) showMenu()
            KeyEvent.KEYCODE_BACK -> if (firstPress) {
                if (searching != null) {
                    searching = null
                    invalidate()
                } else close(null)
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** Not on every repeat of a held key. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (moved) save()
        moved = false
        return super.onKeyUp(keyCode, event)
    }

    private fun again() {
        measureAgain()
        go(row, column)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (placed) again() else grown()
    }

    private fun show(sheet: Int) {
        val book = book ?: return
        val (toRow, toColumn) = places[sheet] ?: (0 to 0)
        book.top = toRow.toFloat()
        book.left = toColumn.toFloat()
        load(sheet)
        save()
    }

    private fun showCell() {
        if (!placed || rows == 0) return
        val cell = cells(row).find { it.column == column }
        val name = if (row > 0) cells(0).find { it.column == column }?.text?.replace('\n', ' ')?.take(40).orEmpty() else ""
        val text = SpannableStringBuilder()
        when {
            cell == null -> text.append(context.getString(R.string.empty_cell))
            cell.holds == Holds.NO_RESULT -> text.append(context.getString(R.string.no_result_long)).append("\n").append(cell.formula)
            else -> {
                text.append(cell.text)
                if (cell.text.length < 30) text.setSpan(RelativeSizeSpan(1.4f), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (cell.formula.isNotEmpty()) text.append("\n\n").append(context.getString(R.string.result_of)).append("\n").append(cell.formula)
                if (cell.exact.isNotEmpty()) text.append("\n\n").append(context.getString(R.string.exact_value, cell.exact))
            }
        }
        tell(context, text, columnName(column) + (row + 1) + if (name.isEmpty()) "" else " · $name")
    }

    // === SECTION: Searching ===

    private fun askSearch() = ask(context, context.getString(R.string.search), query, false) {
        query = it
        search(true)
    }

    /** Looks for the next cell in this sheet, row by row and once around. A new search may also find the chosen cell itself. */
    private fun search(new: Boolean) {
        val lines = lines ?: return
        val (wanted, mine) = query to Any()
        val (fromRow, fromColumn) = row to column
        searching = mine
        invalidate()
        thread {
            fun inRow(i: Int, columns: IntRange) = tableRow(lines.line(i + 1)).find { it.column in columns && it.text.find(wanted, 0) >= 0 }?.let { i to it.column }

            fun inRows(start: Int, end: Int): Pair<Int, Int>? {
                var i = start
                var checked = -1 // up to here the chunk has it somewhere
                while (searching == mine && i < end) {
                    if (i > checked) {
                        val next = lines.after(i + 1) - 1
                        if (lines.around(i + 1).find(wanted, 0) < 0) {
                            i = next
                            continue
                        }
                        checked = next - 1
                    }
                    inRow(i++, 0..MOST_COLUMNS)?.let { return it }
                }
                return null
            }

            fun find(): Pair<Int, Int>? {
                inRow(fromRow, (if (new) fromColumn else fromColumn + 1)..MOST_COLUMNS)?.let { return it }
                while (!lines.complete && searching == mine) Thread.sleep(50)
                return inRows(fromRow + 1, lines.count - 1) ?: inRows(0, fromRow) ?: inRow(fromRow, 0..fromColumn)
            }

            val found = try {
                find()
            } catch (_: IOException) { // closed meanwhile
                null
            }
            post {
                if (searching != mine) return@post
                searching = null
                if (found == null) tell(context, context.getString(R.string.not_in_sheet, wanted)) else {
                    measure(found.first)
                    go(found.first, found.second)
                    save()
                }
                invalidate()
            }
        }
    }

    // === SECTION: Menu ===

    private fun showMenu() {
        val book = book ?: return
        fun switch(key: String, now: Boolean, on: Int, off: Int, then: () -> Unit) = context.getString(if (now) on else off) to {
            settings.edit().putBoolean(key, !now).apply()
            then()
        }
        choose(context, null, buildList {
            add(context.getString(R.string.files_menu) to { close(null) })
            if (placed) {
                if (query.isNotEmpty()) add(context.getString(R.string.search_next, query) to { search(false) })
                add(context.getString(R.string.search) to ::askSearch)
                add(context.getString(R.string.go_to_cell) to {
                    ask(context, context.getString(R.string.go_to_cell_title), "", false) {
                        val (toRow, toColumn) = address(it) ?: return@ask tell(context, context.getString(R.string.not_a_cell, it))
                        measure((toRow ?: row).coerceAtMost(rows - 1))
                        go(toRow ?: row, toColumn ?: column)
                        save()
                    }
                })
                val sheets = head?.sheets.orEmpty()
                if (sheets.size > 1) add(context.getString(R.string.sheets, sheets.size) to {
                    choose(context, context.getString(R.string.sheets, sheets.size), sheets.mapIndexed { i, name -> name to { show(i) } })
                })
                add(switch("night", night, R.string.night_on, R.string.night_off, ::invalidate))
                add(switch("sideways", sideways, R.string.sideways_on, R.string.sideways_off, turn))
                if (book.type == "csv") add(context.getString(R.string.encoding) to {
                    chooseEncoding(context) {
                        book.encoding = it
                        converted(0).delete()
                        load(0)
                        save()
                    }
                })
            }
            add(context.getString(R.string.help) to { tell(context, context.getString(R.string.table_help)) })
        })
    }

    // === SECTION: Drawing ===

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(if (night) Color.BLACK else Color.WHITE)
        val bottom = paperHeight
        val (lines, head) = lines to head
        val message = when {
            !placed || lines == null || head == null -> R.string.opening
            head.chart -> R.string.chart_sheet
            rows == 0 || lines.complete && widths.isEmpty() -> R.string.empty_sheet
            else -> null
        }
        fill.style = Paint.Style.FILL
        if (message != null) {
            label.color = if (night) Color.WHITE else Color.BLACK
            label.textSize = bar * 0.62f
            label.write(canvas, context.getString(message), width / 2f, bottom / 2, Paint.Align.CENTER)
        } else {
            settle()
            drawTable(canvas, bottom)
        }

        // The strip with the cell and the sheet, and the bar with the keys.
        val pad = bar * 0.3f
        fill.style = Paint.Style.FILL
        fill.color = BACKGROUND
        canvas.drawRect(0f, bottom, width.toFloat(), bottom + bar, fill)
        fill.color = HEADER
        canvas.drawRect(0f, bottom + bar, width.toFloat(), height.toFloat(), fill)
        val (strip, keys) = bottom + bar / 2 to bottom + bar * 1.5f
        label.color = Color.WHITE
        label.textSize = bar * 0.62f
        label.write(canvas, context.getString(R.string.menu), pad, keys, Paint.Align.LEFT)
        if (head == null || lines == null) return
        if (message == null) label.write(canvas, context.getString(R.string.ok_cell), width - pad, keys, Paint.Align.RIGHT)

        val hint = when {
            searching != null -> R.string.searching
            !lines.complete -> R.string.loading
            head.sheets.size > 1 -> R.string.next_sheet
            else -> null
        }
        var x = pad
        if (message == null) {
            label.color = SELECTED
            val at = columnName(column) + (row + 1)
            label.write(canvas, at, x, strip, Paint.Align.LEFT)
            x += label.measureText(at) + pad
        }
        var end = width - pad
        if (hint != null) {
            label.color = DIM
            label.textSize = bar * 0.55f
            label.write(canvas, context.getString(hint), end, strip, Paint.Align.RIGHT)
            end -= label.measureText(context.getString(hint)) + pad
        }
        if (head.sheets.size < 2) return
        label.color = Color.WHITE
        label.textSize = bar * 0.62f
        val which = context.getString(R.string.sheet_of, (book?.page ?: 0) + 1, head.sheets.size)
        val name = TextUtils.ellipsize(head.sheets[book?.page ?: 0], label, maxOf(0f, end - x - label.measureText(which)), TextUtils.TruncateAt.END)
        label.write(canvas, "$name$which", x, strip, Paint.Align.LEFT)
    }

    private fun drawTable(canvas: Canvas, bottom: Float) {
        val (stay, stayColumns) = frozenRows() to frozenColumns()
        val edge = wide(0 until stayColumns)
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), bottom)
        var y = 0f
        for (i in (0 until minOf(stay, rows)) + (top until rows)) {
            if (y >= bottom) break
            val cells = cells(i).associateBy { it.column }
            var x = 0f
            for (c in (0 until stayColumns) + (left until widths.size)) {
                if (x >= width) break
                val wide = widths[c]
                drawCell(canvas, cells[c], x, y, wide, i < stay || c < stayColumns, i == row && c == column)
                x += wide
            }
            y += rowHeight
        }
        // Thick lines behind what stays.
        fill.style = Paint.Style.FILL
        fill.color = if (night) Color.LTGRAY else Color.BLACK
        val thick = maxOf(1f, size * 0.12f)
        val low = minOf(y, bottom)
        if (rows > stay) canvas.drawRect(0f, stay * rowHeight - thick, width.toFloat(), stay * rowHeight, fill)
        if (widths.size > stayColumns) canvas.drawRect(edge - thick, 0f, edge, low, fill)
        canvas.restore()
    }

    private fun drawCell(canvas: Canvas, cell: Cell?, x: Float, y: Float, wide: Float, stays: Boolean, chosen: Boolean) {
        fill.style = Paint.Style.FILL
        fill.color = when {
            chosen -> SELECTED
            stays -> if (night) Color.rgb(45, 52, 62) else Color.rgb(225, 230, 238)
            else -> if (night) Color.BLACK else Color.WHITE
        }
        canvas.drawRect(x, y, x + wide, y + rowHeight, fill)
        fill.style = Paint.Style.STROKE
        fill.color = if (chosen) Color.BLACK else if (night) Color.DKGRAY else LINE
        canvas.drawRect(x, y, x + wide - 1, y + rowHeight - 1, fill)
        if (cell == null) return
        label.color = when {
            chosen -> Color.BLACK
            cell.holds == Holds.NO_RESULT -> Color.GRAY
            else -> if (night) Color.rgb(225, 228, 232) else Color.BLACK
        }
        label.textSize = size
        // A number that is cut off ends with "…", so it can't be mistaken for another one.
        val text = TextUtils.ellipsize(shown(cell).take(200), label, wide - 2 * inner + 1, TextUtils.TruncateAt.END).toString()
        val middle = y + rowHeight / 2
        when (cell.holds) {
            Holds.TEXT -> label.write(canvas, text, x + inner, middle, Paint.Align.LEFT)
            Holds.NUMBER -> label.write(canvas, text, x + wide - inner, middle, Paint.Align.RIGHT)
            else -> label.write(canvas, text, x + wide / 2, middle, Paint.Align.CENTER)
        }
    }
}
