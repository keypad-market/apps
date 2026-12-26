package io.github.djmcc34.dogear

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.ask
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.tell
import io.github.djmcc34.shared.turned
import io.github.djmcc34.shared.write
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** Text sizes, as a share of the longer side of the screen. */
private val SIZES = listOf(0.042f, 0.048f, 0.056f, 0.066f, 0.08f, 0.1f)
private const val MARKED = 0xFFFFD600.toInt()

/** Shows text and Word files, laid out for the screen. Only what is on the screen, and a little around it, is in memory. */
class TextReader(
    context: Context, private val settings: SharedPreferences,
    private val save: () -> Unit, private val turn: () -> Unit, private val close: (error: Int?) -> Unit,
    private val showPicture: (File, type: String) -> Unit,
) : View(context) {
    private class Piece(val layout: StaticLayout, val x: Float, val y: Float)

    /** A block as it is drawn. [lines] are the edges of a table row or picture. */
    private class Laid(val block: Block, val height: Float, val pieces: List<Piece>, val lines: FloatArray?)

    private class Match(val line: Int, val part: Int, val at: Int, val length: Int)

    private var book: Book? = null
    private lateinit var file: File
    private lateinit var converted: File
    private var link: Link? = null
    private var lines: Lines? = null

    /** The block at the top of the screen, and how much of it is above the screen, in pixels. */
    private var first = 0
    private var shift = 0f
    private var placed = false
    private var moved = false
    private val laid = HashMap<Int, Laid>()

    private var query = ""
    private var match: Match? = null
    private var searching: Any? = null

    private val night get() = settings.getBoolean("night", false)
    private val sideways get() = settings.getBoolean("sideways", false)
    val isOpen get() = book != null
    val wantsSideways get() = lines != null && sideways
    private val sizeIndex get() = settings.getInt("textSize", 1).coerceIn(SIZES.indices)

    private val fill = Paint()
    private val label = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bar get() = maxOf(width, height) * 0.075f
    private val paperHeight get() = height - bar.toInt()
    private val pad get() = bar * 0.3f
    private val ink get() = if (night) Color.rgb(225, 228, 232) else Color.BLACK

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    // === SECTION: Opening ===

    fun open(book: Book, file: File, converted: File) {
        stop()
        this.book = book
        this.file = file
        this.converted = converted
        if (book.kind != Kind.WORD || converted.exists()) read() else link = serve(context, { binder ->
            val part = File(converted.path + ".part")
            give(file, part) { from, to ->
                binder.call(CONVERT, {
                    it.writeFileDescriptor(from.fileDescriptor)
                    it.writeFileDescriptor(to.fileDescriptor)
                }) {}
            }
            if (!part.renameTo(converted)) throw IOException()
        }, { close(if (it is UnsupportedOperationException) R.string.too_large else R.string.broken) }, ::read)
        invalidate()
    }

    private fun read() {
        val book = book ?: return
        val mine = try {
            if (book.kind == Kind.WORD) Lines(converted, "UTF-8", Int.MAX_VALUE) else {
                val start = ByteArray(1 shl 16).let { bytes -> bytes.copyOf(file.inputStream().use { it.fill(bytes) }) }
                Lines(file, book.encoding.ifEmpty { encodingOf(start) })
            }
        } catch (_: IOException) {
            return close(R.string.broken)
        }
        lines = mine
        placed = false
        book.pages = 1
        turn()
        thread {
            try {
                mine.read({ lines != mine }, progress = { post { if (lines == mine) grown() } })
            } catch (_: IOException) { // closed, or the phone's memory card is gone
            }
        }
    }

    /** More lines are known. Goes to where the book was left as soon as that is among them. */
    private fun grown() {
        val (book, lines) = (book ?: return) to (lines ?: return)
        if (!placed && width > 0 && (lines.count > book.page || lines.complete)) {
            placed = true
            jump(book.page, book.left.toInt())
        }
        invalidate()
    }

    fun stop() {
        remember()
        link?.close()
        link = null
        lines?.close()
        lines = null
        searching = null
        match = null
        query = ""
        laid.clear()
        book = null
    }

    /** Puts the place on the screen into the book, by letter: line numbers change with the text size. */
    fun remember() {
        val (book, lines) = (book ?: return) to (lines ?: return)
        if (!placed) return
        book.page = first
        val top = if (first < lines.count) at(first).pieces.lastOrNull() else null
        book.left = if (top == null || at(first).block.cells.isNotEmpty()) 0f
        else top.layout.run { getLineStart(getLineForVertical((shift - top.y).toInt().coerceAtLeast(0))) }.toFloat()
        book.top = if (atEnd()) 100f else lines.place(first) * 100
    }

    // === SECTION: Laying out ===

    private fun at(line: Int) = laid[line] ?: lay(line).also {
        if (laid.size > 100) laid.clear()
        laid[line] = it
    }

    private fun blockOf(line: Int): Block {
        val raw = lines?.line(line).orEmpty()
        return when (book?.type) {
            "docx" -> wordBlock(raw)
            "md" -> markdownBlock(raw)
            else -> Block(raw)
        }
    }

    private fun lay(line: Int): Laid {
        val block = blockOf(line)
        val size = maxOf(width, height) * SIZES[sizeIndex]
        val room = width - 2 * pad
        val gap = size * 0.35f
        if (block.picture != null) {
            val text = context.getString(R.string.picture_named, block.text)
            val layout = layout(SpannableString(TextUtils.ellipsize(text, paint(size), room - size, TextUtils.TruncateAt.MIDDLE)), size, room - size, Color.BLACK)
            val high = layout.height + size
            return Laid(block, high + 2 * gap, listOf(Piece(layout, pad + size / 2, gap + size / 2)), floatArrayOf(pad, gap, pad + room, gap + high))
        }
        if (block.missing != null) {
            val text = SpannableString(context.getString(R.string.not_shown, context.getString(when (block.missing) {
                Missing.CHART -> R.string.missing_chart
                Missing.DIAGRAM -> R.string.missing_diagram
                Missing.TEXT_BOX -> R.string.missing_text_box
                Missing.DRAWING -> R.string.missing_drawing
                Missing.OBJECT -> R.string.missing_object
            })))
            text.setSpan(StyleSpan(Typeface.ITALIC), 0, text.length, 0)
            val layout = layout(text, size, room, Color.GRAY)
            return Laid(block, layout.height + 2 * gap, listOf(Piece(layout, pad, gap)), null)
        }
        if (block.cells.isNotEmpty()) return layRow(line, block, size, room, gap)

        val large = size * when (block.heading) { 0 -> 1f; 1 -> 1.4f; 2 -> 1.25f; 3 -> 1.12f; else -> 1.05f }
        val space = if (block.heading > 0) gap * 2 else if (book?.type == "docx") gap else 0f
        var x = pad + block.indent * size
        val pieces = mutableListOf<Piece>()
        if (block.marker.isNotEmpty()) {
            val wide = paint(size).measureText(block.marker) + size * 0.4f
            pieces += Piece(layout(SpannableString(block.marker), size, wide, ink), x, space)
            x += wide
        }
        val text = styled(line, block, 0)
        if (block.heading > 0) text.setSpan(StyleSpan(Typeface.BOLD), 0, text.length, 0)
        val layout = layout(text, large, width - pad - x, ink)
        pieces += Piece(layout, x, space)
        return Laid(block, space + layout.height, pieces, null)
    }

    private fun layRow(line: Int, block: Block, size: Float, room: Float, gap: Float): Laid {
        val inner = gap
        val sum = block.widths.sum().toFloat()
        // Columns that would be too narrow to read go below each other.
        val stacked = block.widths.any { room * it / sum < size * 3.2f + 2 * inner }
        val pieces = mutableListOf<Piece>()
        val edges = mutableListOf<Float>()
        fun box(x0: Float, y0: Float, x1: Float, y1: Float) { edges += listOf(x0, y0, x1, y1) }
        var bottom = 0f
        if (stacked) {
            for (i in block.cells.indices) if (block.cells[i].text.isNotBlank()) {
                val layout = layout(styled(line, block, i), size, room - 2 * inner, ink)
                pieces += Piece(layout, pad + inner, bottom + inner / 2)
                bottom += layout.height + inner / 2
            }
            bottom += inner / 2
            box(pad, 0f, pad + room, bottom)
        } else {
            var x = pad
            val xs = mutableListOf(x)
            for (i in block.cells.indices) {
                val wide = room * block.widths[i] / sum
                val layout = layout(styled(line, block, i), size, wide - 2 * inner, ink)
                pieces += Piece(layout, x + inner, inner / 2)
                bottom = maxOf(bottom, layout.height + inner)
                x += wide
                xs += x
            }
            for (i in block.cells.indices) box(xs[i], 0f, xs[i + 1], bottom)
        }
        return Laid(block, bottom, pieces, edges.toFloatArray())
    }

    private fun styled(line: Int, block: Block, part: Int): SpannableString {
        val from = block.parts[part]
        val text = SpannableString(from.text)
        for (r in from.bold) text.setSpan(StyleSpan(Typeface.BOLD), r.first, r.last + 1, 0)
        for (r in from.italic) text.setSpan(StyleSpan(Typeface.ITALIC), r.first, r.last + 1, 0)
        match?.let {
            if (it.line != line || it.part != part || it.at + it.length > text.length) return@let
            text.setSpan(BackgroundColorSpan(MARKED), it.at, it.at + it.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(ForegroundColorSpan(Color.BLACK), it.at, it.at + it.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return text
    }

    private fun paint(size: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size }

    private fun layout(text: CharSequence, size: Float, room: Float, color: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint(size).apply { this.color = color }, room.toInt().coerceAtLeast(1)).build()

    private fun again() {
        remember()
        laid.clear()
        book?.let { jump(it.page, it.left.toInt()) }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        laid.clear()
        // The place was kept before the turn, when the lines were still those of the old width.
        if (placed) book?.let { jump(it.page, it.left.toInt()) } else grown()
    }

    // === SECTION: Moving ===

    /** Shows [line] at the top, from the line of text on that has the letter [char]. */
    private fun jump(line: Int, char: Int, above: Float = 0f, part: Int = -1) {
        val count = lines?.count ?: return
        first = line.coerceIn(0, maxOf(0, count - 1))
        shift = 0f
        if (first < count) {
            val here = at(first)
            val piece = if (part < 0) here.pieces.lastOrNull() else here.pieces.getOrNull(part)
            if (piece != null && char > 0) shift = piece.y + piece.layout.run { getLineTop(getLineForOffset(char.coerceAtMost(text.length))) }
        }
        shift -= above
        settle()
        remember()
        invalidate()
    }

    /** Keeps the place inside the text, without an empty screen at the end. */
    private fun settle() {
        val count = lines?.count ?: return
        if (count == 0) return
        fun back() {
            while (shift < 0 && first > 0) shift += at(--first).height
            shift = shift.coerceAtLeast(0f)
        }
        back()
        while (first < count - 1 && shift >= at(first).height) shift -= at(first++).height
        val missing = paperHeight - below(count)
        if (missing > 0) {
            shift -= missing
            back()
        }
    }

    /** How much text there is from the top of the screen on, at least when it is less than a screen. */
    private fun below(count: Int): Float {
        var high = -shift
        var i = first
        while (i < count && high <= paperHeight) high += at(i++).height
        return high
    }

    private fun atEnd(): Boolean {
        val lines = lines ?: return true
        return lines.complete && below(lines.count) <= paperHeight + 1
    }

    private fun scroll(screens: Float) {
        if (!placed) return
        shift += screens * paperHeight
        settle()
        remember()
        moved = true
        invalidate()
    }

    /** The first picture on the screen. */
    private fun picture(): Int? {
        val count = lines?.count ?: return null
        var y = -shift
        var i = first
        while (i < count && y < paperHeight) {
            val here = at(i)
            if (here.block.picture != null && y + here.height / 2 > 0 && y + here.height / 2 < paperHeight) return i
            y += here.height
            i++
        }
        return null
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val firstPress = event.repeatCount == 0
        if (book == null) return super.onKeyDown(keyCode, event)
        when (turned(keyCode, context)) {
            KeyEvent.KEYCODE_DPAD_UP -> scroll(-0.2f)
            KeyEvent.KEYCODE_DPAD_DOWN -> scroll(0.2f)
            KeyEvent.KEYCODE_2 -> scroll(-0.9f)
            KeyEvent.KEYCODE_8 -> scroll(0.9f)
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                if (firstPress) picture()?.let(::openPicture) ?: scroll(0.9f)
            KeyEvent.KEYCODE_STAR -> if (firstPress && placed) {
                settings.edit().putInt("textSize", (sizeIndex + 1) % SIZES.size).apply()
                again()
            }
            KeyEvent.KEYCODE_POUND -> if (firstPress) if (query.isEmpty()) askSearch() else search()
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

    private fun openPicture(line: Int) {
        val path = at(line).block.picture ?: return
        val to = File(context.cacheDir, "picture")
        link?.close()
        link = serve(context, { binder ->
            give(file, to) { a, b ->
                binder.call(EXTRACT, {
                    it.writeFileDescriptor(a.fileDescriptor)
                    it.writeFileDescriptor(b.fileDescriptor)
                    it.writeString(path)
                }) {}
            }
        }, { tell(context, context.getString(R.string.picture_broken)) }) {
            val start = ByteArray(64).let { bytes -> bytes.copyOf(to.inputStream().use { it.fill(bytes) }) }
            val type = try {
                typeOf(start, "")
            } catch (_: Refused) {
                ""
            }
            if (TYPES[type] == Kind.PICTURE) showPicture(to, type)
            else tell(context, context.getString(R.string.picture_kind, path.substringAfterLast('.').uppercase().take(5)))
        }
    }

    // === SECTION: Searching ===

    private fun askSearch() = ask(context, context.getString(R.string.search), query, false) {
        query = it
        match = null
        laid.clear()
        search()
    }

    /** Looks for the next place after the last one, or from the top of the screen on, and once around. */
    private fun search() {
        val lines = lines ?: return
        val book = book ?: return
        val from = match ?: Match(first, 0, -1, 0)
        val (wanted, mine) = query to Any()
        val plain = book.type == "txt" // the others have marks between the words
        searching = mine
        invalidate()
        thread {
            fun inLine(i: Int, part0: Int, at0: Int): Match? {
                val parts = blockOf(i).parts
                for (p in part0 until parts.size) {
                    val at = parts[p].text.find(wanted, if (p == part0) at0 else 0)
                    if (at >= 0) return Match(i, p, at, wanted.length)
                }
                return null
            }

            fun inLines(start: Int, end: Int): Match? {
                var i = start
                var checked = -1 // up to here the chunk has it somewhere
                while (searching == mine) {
                    if (i >= end) return null
                    if (plain && i > checked) {
                        val next = lines.after(i)
                        if (lines.around(i).find(wanted, 0) < 0) {
                            i = next
                            continue
                        }
                        checked = next - 1
                    }
                    inLine(i++, 0, 0)?.let { return it }
                }
                return null
            }

            fun find(): Match? {
                inLine(from.line, from.part, from.at + 1)?.let { return it }
                while (!lines.complete && searching == mine) Thread.sleep(50)
                return inLines(from.line + 1, lines.count) ?: inLines(0, from.line + 1)
            }

            val found = try {
                find()
            } catch (_: IOException) { // closed meanwhile
                null
            }
            post {
                if (searching != mine || this.book != book) return@post
                searching = null
                if (found == null) tell(context, context.getString(R.string.not_found, wanted)) else {
                    match = found
                    laid.clear()
                    jump(found.line, found.at.coerceAtLeast(1), paperHeight / 4f, found.part + markers(found.line))
                    save()
                }
                invalidate()
            }
        }
    }

    /** The bullet or number of a list item is a piece of its own, before the text. */
    private fun markers(line: Int) = if (at(line).block.marker.isEmpty()) 0 else 1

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
                if (query.isNotEmpty()) add(context.getString(R.string.search_next, query) to ::search)
                add(context.getString(R.string.search) to ::askSearch)
                add(context.getString(R.string.go_to_percent) to {
                    ask(context, context.getString(R.string.go_to_percent_title), "", true) {
                        lines?.run { jump(lineAt((it.toIntOrNull() ?: return@ask).coerceIn(0, 100) / 100f), 0) }
                        save()
                    }
                })
                add(switch("night", night, R.string.night_on, R.string.night_off, ::again))
                add(switch("sideways", sideways, R.string.sideways_on, R.string.sideways_off, turn))
                if (book.kind == Kind.TEXT) add(context.getString(R.string.encoding) to {
                    chooseEncoding(context) {
                        remember()
                        book.encoding = it
                        book.page = 0 // lines may end elsewhere now
                        book.left = 0f
                        lines?.close()
                        laid.clear()
                        save()
                        read()
                    }
                })
            }
            add(context.getString(R.string.help) to { tell(context, context.getString(R.string.text_help)) })
        })
    }

    // === SECTION: Drawing on the screen ===

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(if (night) Color.BLACK else Color.WHITE)
        val bottom = paperHeight.toFloat()
        val middle = width / 2f
        val lines = lines
        label.color = ink
        label.textSize = bar * 0.68f
        val ready = lines != null && placed
        val picture = if (ready) picture() else null
        if (!ready) label.write(canvas, context.getString(R.string.opening), middle, bottom / 2, Paint.Align.CENTER)
        else if (lines.count == 0) label.write(canvas, context.getString(R.string.empty_file), middle, bottom / 2, Paint.Align.CENTER)
        else {
            settle()
            var y = -shift
            var i = first
            while (i < lines.count && y < bottom) {
                val here = at(i)
                draw(canvas, here, y, i == picture)
                y += here.height
                i++
            }
        }

        fill.style = Paint.Style.FILL
        fill.color = HEADER
        canvas.drawRect(0f, bottom, width.toFloat(), height.toFloat(), fill)
        val y = (bottom + height) / 2
        label.color = Color.WHITE
        label.textSize = bar * 0.62f
        label.write(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
        if (!ready) return
        val ok = if (picture != null) R.string.ok_picture else R.string.ok_down
        label.write(canvas, context.getString(ok), width - pad, y, Paint.Align.RIGHT)
        label.color = DIM
        val place = if (searching != null) context.getString(R.string.searching)
        else context.getString(R.string.percent, if (atEnd()) 100 else (lines.place(first) * 100).toInt())
        label.write(canvas, place, middle, y, Paint.Align.CENTER)
    }

    private fun draw(canvas: Canvas, here: Laid, y: Float, selected: Boolean) {
        here.lines?.let { edges ->
            for (i in edges.indices step 4) {
                if (here.block.picture != null) {
                    fill.style = Paint.Style.FILL
                    fill.color = if (selected) MARKED else Color.LTGRAY
                    canvas.drawRect(edges[i], y + edges[i + 1], edges[i + 2], y + edges[i + 3], fill)
                }
                fill.style = Paint.Style.STROKE
                fill.color = Color.GRAY
                canvas.drawRect(edges[i], y + edges[i + 1], edges[i + 2], y + edges[i + 3], fill)
            }
        }
        for (p in here.pieces) {
            canvas.save()
            canvas.translate(p.x, y + p.y)
            // Only the lines on the screen: a block can be much taller.
            canvas.clipRect(-pad, -(y + p.y), width.toFloat(), paperHeight - (y + p.y))
            p.layout.draw(canvas)
            canvas.restore()
        }
    }
}
