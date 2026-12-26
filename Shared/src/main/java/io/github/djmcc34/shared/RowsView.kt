package io.github.djmcc34.shared

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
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

/** One line of a [RowsView]. Without [below], the name stands alone; with [marked], there is a box to tick before it. */
class Row(val name: String, val below: String? = null, val tag: String = "", val marked: Boolean? = null)

/** A list of files that fills the screen, with a bar above and below. */
abstract class RowsView(context: Context) : View(context) {
    protected var selected = 0
    private var first = 0
    private val fill = Paint()
    private val edge = Paint().apply { style = Paint.Style.STROKE }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)

    protected abstract val title: String
    protected abstract val info: String
    protected abstract val okHint: String
    protected abstract val count: Int
    protected abstract fun row(i: Int): Row

    /** Shown when there are no rows. */
    protected open val empty = ""

    protected abstract fun open()
    protected abstract fun showMenu()
    protected abstract fun back()

    /** The app's own keys; true when [keyCode] is one. */
    protected open fun press(keyCode: Int) = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private val shown get() = ((height - 2 * height * 0.08f) / (height * 0.14f)).toInt().coerceAtLeast(1)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val firstPress = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> if (count > 0) selected = Math.floorMod(selected - 1, count)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> if (count > 0) selected = Math.floorMod(selected + 1, count)
            KeyEvent.KEYCODE_DPAD_LEFT -> selected = (selected - shown).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> selected = (selected + shown).coerceAtMost(maxOf(0, count - 1))
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (firstPress) open()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (firstPress) showMenu()
            KeyEvent.KEYCODE_BACK -> if (firstPress) back()
            else -> if (firstPress && !press(keyCode)) return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val bar = height * 0.08f
        val pad = width * 0.03f
        val row = height * 0.14f
        selected = selected.coerceIn(0, maxOf(0, count - 1))
        first = first.coerceIn(maxOf(0, selected - shown + 1), selected).coerceAtMost(maxOf(0, count - shown))
        for (i in first until minOf(count, first + shown)) {
            val y = bar + (i - first) * row
            val focused = i == selected
            fill.color = if (focused) SELECTED else BACKGROUND
            canvas.drawRect(0f, y, width.toFloat(), y + row - 1, fill)
            fill.color = HEADER
            canvas.drawRect(0f, y + row - 1, width.toFloat(), y + row, fill)
            text.color = if (focused) Color.BLACK else Color.WHITE
            text.typeface = if (focused) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            text.textSize = height * 0.052f
            val line = row(i)
            var x = pad
            if (line.marked != null) {
                edge.color = text.color
                val box = height * 0.044f
                val top = y + (row - box) / 2
                canvas.drawRect(x, top, x + box, top + box, edge)
                if (line.marked) {
                    tick.color = text.color
                    tick.strokeWidth = box * 0.15f
                    canvas.drawLine(x + box * 0.18f, top + box * 0.5f, x + box * 0.42f, top + box * 0.76f, tick)
                    canvas.drawLine(x + box * 0.4f, top + box * 0.76f, x + box * 0.84f, top + box * 0.2f, tick)
                }
                x += box + pad
            }
            if (line.below == null) {
                text.write(canvas, fitted(line.name, width - pad - x), x, y + row / 2, Paint.Align.LEFT)
                continue
            }
            text.write(canvas, fitted(line.name, width - pad - x), x, y + row * 0.3f, Paint.Align.LEFT)
            text.typeface = Typeface.DEFAULT
            text.textSize = height * 0.043f
            if (!focused) text.color = DIM
            text.write(canvas, line.below, x, y + row * 0.72f, Paint.Align.LEFT)
            if (line.tag.isEmpty()) continue
            text.typeface = Typeface.DEFAULT_BOLD
            text.textSize = height * 0.034f
            text.write(canvas, line.tag, width - pad * 1.6f, y + row * 0.72f, Paint.Align.RIGHT)
            edge.color = text.color
            canvas.drawRect(width - pad * 2.2f - text.measureText(line.tag), y + row * 0.55f, width - pad, y + row * 0.89f, edge)
        }

        text.typeface = Typeface.DEFAULT
        text.textSize = height * 0.052f
        text.color = DIM
        if (count == 0) text.write(canvas, empty, width / 2f, height / 2f, Paint.Align.CENTER)

        fill.color = HEADER
        canvas.drawRect(0f, 0f, width.toFloat(), bar, fill)
        canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), fill)
        text.textSize = bar * 0.6f
        text.write(canvas, info, width - pad, bar / 2, Paint.Align.RIGHT)
        val room = width - 3 * pad - text.measureText(info)
        text.color = Color.WHITE
        text.write(canvas, context.getString(R.string.menu), pad, height - bar / 2, Paint.Align.LEFT)
        text.write(canvas, okHint, width - pad, height - bar / 2, Paint.Align.RIGHT)
        text.textSize = bar * 0.68f
        text.typeface = Typeface.DEFAULT_BOLD
        text.write(canvas, fitted(title, room), pad, bar / 2, Paint.Align.LEFT)
    }

    private fun fitted(s: String, room: Float) = TextUtils.ellipsize(s, text, room, TextUtils.TruncateAt.MIDDLE).toString()
}
