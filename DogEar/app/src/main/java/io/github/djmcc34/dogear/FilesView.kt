package io.github.djmcc34.dogear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.Formatter
import android.view.KeyEvent
import android.view.View

val BACKGROUND = Color.parseColor("#101820")
val HEADER = Color.parseColor("#2C3A47")
val SELECTED = Color.parseColor("#FFD600")
val DIM = Color.parseColor("#A9B6C2")

/** Digits and capitals have no descent, so center on cap height rather than the full line. */
fun Paint.write(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
    textAlign = align
    canvas.drawText(s, x, y + textSize * 0.36f, this)
}

/** The files that the app keeps, with a last row to add one. */
class FilesView(
    context: Context, private val books: Books,
    private val open: (Book) -> Unit, private val add: () -> Unit, private val leave: () -> Unit,
) : View(context) {
    private val list get() = books.shelf.books
    private var selected = 0
    private var first = 0
    private val fill = Paint()
    private val edge = Paint().apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    fun toTop() {
        selected = 0
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val firstPress = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> selected = Math.floorMod(selected - 1, list.size + 1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> selected = Math.floorMod(selected + 1, list.size + 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 ->
                if (firstPress) list.getOrNull(selected)?.let(open) ?: add()
            KeyEvent.KEYCODE_POUND -> if (firstPress) add()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (firstPress) showMenu()
            KeyEvent.KEYCODE_BACK -> if (firstPress) leave()
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    private fun showMenu() {
        val book = list.getOrNull(selected)
        choose(context, book?.name, buildList {
            add(context.getString(R.string.add) to add)
            if (book != null) add(context.getString(R.string.remove) to {
                confirm(context, context.getString(R.string.confirm_remove, book.name)) {
                    books.remove(book)
                    selected = selected.coerceAtMost(list.size)
                    invalidate()
                }
            })
            add(context.getString(R.string.help) to { tell(context, context.getString(R.string.files_help)) })
        })
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val bar = height * 0.08f
        val pad = width * 0.03f
        val row = height * 0.14f
        val shown = ((height - 2 * bar) / row).toInt().coerceAtLeast(1)
        selected = selected.coerceIn(0, list.size)
        first = first.coerceIn(maxOf(0, selected - shown + 1), selected).coerceAtMost(maxOf(0, list.size + 1 - shown))
        for (i in first..minOf(list.size, first + shown - 1)) {
            val y = bar + (i - first) * row
            val focused = i == selected
            fill.color = if (focused) SELECTED else BACKGROUND
            canvas.drawRect(0f, y, width.toFloat(), y + row - 1, fill)
            fill.color = HEADER
            canvas.drawRect(0f, y + row - 1, width.toFloat(), y + row, fill)
            text.color = if (focused) Color.BLACK else Color.WHITE
            text.typeface = if (focused) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            text.textSize = height * 0.052f
            val book = list.getOrNull(i)
            if (book == null) {
                text.write(canvas, context.getString(R.string.add_row), pad, y + row / 2, Paint.Align.LEFT)
                continue
            }
            text.write(canvas, fitted(book.name, width - 2 * pad), pad, y + row * 0.3f, Paint.Align.LEFT)
            text.typeface = Typeface.DEFAULT
            text.textSize = height * 0.043f
            if (!focused) text.color = DIM
            val size = Formatter.formatShortFileSize(context, book.size)
            val place = when {
                book.kind == Kind.PICTURE -> size
                book.pages == 0 -> context.getString(R.string.new_size, size)
                book.kind == Kind.PDF -> context.getString(R.string.page_size, book.page + 1, book.pages, size)
                book.kind == Kind.TABLE -> if (book.pages > 1) context.getString(R.string.sheet_size, book.page + 1, book.pages, size) else size
                else -> context.getString(R.string.percent_size, book.top.toInt(), size)
            }
            text.write(canvas, place, pad, y + row * 0.72f, Paint.Align.LEFT)
            text.typeface = Typeface.DEFAULT_BOLD
            text.textSize = height * 0.034f
            text.write(canvas, book.type.uppercase(), width - pad * 1.6f, y + row * 0.72f, Paint.Align.RIGHT)
            edge.color = text.color
            canvas.drawRect(width - pad * 2.2f - text.measureText(book.type.uppercase()), y + row * 0.55f, width - pad, y + row * 0.89f, edge)
        }

        fill.color = HEADER
        canvas.drawRect(0f, 0f, width.toFloat(), bar, fill)
        canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), fill)
        text.color = Color.WHITE
        text.textSize = bar * 0.68f
        text.typeface = Typeface.DEFAULT_BOLD
        text.write(canvas, context.getString(R.string.app_name), pad, bar / 2, Paint.Align.LEFT)
        text.typeface = Typeface.DEFAULT
        text.textSize = bar * 0.6f
        text.write(canvas, context.getString(R.string.menu), pad, height - bar / 2, Paint.Align.LEFT)
        val ok = if (selected < list.size) R.string.ok_open else R.string.ok_add
        text.write(canvas, context.getString(ok), width - pad, height - bar / 2, Paint.Align.RIGHT)
        text.color = DIM
        text.write(canvas, resources.getQuantityString(R.plurals.files, list.size, list.size), width - pad, bar / 2, Paint.Align.RIGHT)
    }

    private fun fitted(s: String, room: Float) = TextUtils.ellipsize(s, text, room, TextUtils.TruncateAt.MIDDLE).toString()
}
