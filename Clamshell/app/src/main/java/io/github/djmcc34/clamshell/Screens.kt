package io.github.djmcc34.clamshell

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.write

private const val ROWS = 9

/** A full screen with a bar above and below. */
abstract class Screen(context: Context) : View(context) {
    protected val fill = Paint()
    protected val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    protected val bar get() = height * 0.078f
    protected val edge get() = width * 0.03f

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    protected fun bars(canvas: Canvas, title: String, info: String, left: String, right: String) {
        fill.color = HEADER
        canvas.drawRect(0f, 0f, width.toFloat(), bar, fill)
        canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), fill)
        text.typeface = Typeface.DEFAULT
        text.textSize = bar * 0.6f
        text.color = DIM
        text.write(canvas, info, width - edge, bar / 2, Paint.Align.RIGHT)
        val room = width - 3 * edge - text.measureText(info)
        text.color = Color.WHITE
        text.write(canvas, left, edge, height - bar / 2, Paint.Align.LEFT)
        text.write(canvas, right, width - edge, height - bar / 2, Paint.Align.RIGHT)
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = bar * 0.66f
        text.write(canvas, fitted(title, room), edge, bar / 2, Paint.Align.LEFT)
        text.typeface = Typeface.DEFAULT
    }

    protected fun fitted(s: String, room: Float) = TextUtils.ellipsize(s, text, room, TextUtils.TruncateAt.END).toString()

    protected fun paragraph(canvas: Canvas, s: String, x: Float, y: Float, lines: Int = 99): Float {
        text.textAlign = Paint.Align.LEFT
        val layout = StaticLayout.Builder.obtain(s, 0, s.length, text, (width - x - edge).toInt())
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE).build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
        return y + layout.height
    }
}

/** A row to pick with OK or its number. [detail] is shown below the list while it is selected. */
class Item(val name: String, val detail: String = "", val mark: String = "", val key: Any? = null, val open: () -> Unit)

/** Nine rows at a time, picked by 1 to 9. */
class PickView(context: Context, private val title: String, private val okHint: String, private val load: () -> List<Item>, private val onMenu: (Item?) -> Unit, private val onBack: () -> Unit, private var selected: Int = 0) : Screen(context) {
    private var items = load()
    private val page get() = selected / ROWS

    fun reload() {
        items = load()
        selected = selected.coerceIn(0, maxOf(0, items.size - 1))
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        val last = items.size - 1
        when (keyCode) {
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> if (first) (page * ROWS + keyCode - KeyEvent.KEYCODE_1).let {
                if (it <= last) {
                    selected = it
                    items[it].open()
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> if (last >= 0) selected = Math.floorMod(selected - 1, items.size)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (last >= 0) selected = (selected + 1) % items.size
            KeyEvent.KEYCODE_DPAD_LEFT -> selected = maxOf(0, page - 1) * ROWS
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_POUND -> if ((page + 1) * ROWS <= last) selected = (page + 1) * ROWS
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) items.getOrNull(selected)?.open?.invoke()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) onMenu(items.getOrNull(selected))
            KeyEvent.KEYCODE_BACK -> if (first) onBack()
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val pages = (items.size + ROWS - 1) / ROWS
        val row = height * 0.0735f
        for (i in 0 until ROWS) {
            val item = items.getOrNull(page * ROWS + i) ?: break
            val focused = page * ROWS + i == selected
            val y = bar + i * row
            if (focused) {
                fill.color = SELECTED
                canvas.drawRect(0f, y, width.toFloat(), y + row, fill)
            }
            text.textSize = height * 0.043f
            text.typeface = Typeface.DEFAULT
            text.color = if (focused) Color.BLACK else DIM
            text.write(canvas, "${i + 1}", edge, y + row / 2, Paint.Align.LEFT)
            text.write(canvas, item.mark, width - edge, y + row / 2, Paint.Align.RIGHT)
            val room = width - 5.5f * edge - text.measureText(item.mark)
            text.textSize = height * 0.05f
            text.typeface = if (focused) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            if (!focused) text.color = Color.WHITE
            text.write(canvas, fitted(item.name, room), edge * 3.4f, y + row / 2, Paint.Align.LEFT)
        }
        val below = bar + ROWS * row
        fill.color = HEADER
        canvas.drawRect(0f, below, width.toFloat(), below + 1, fill)
        items.getOrNull(selected)?.detail?.let {
            text.typeface = Typeface.MONOSPACE
            text.textSize = height * 0.04f
            text.color = Color.WHITE
            paragraph(canvas, it, edge, below + 4, 3)
        }
        bars(canvas, title, if (pages > 1) "${page + 1}/$pages  ◄ ►" else "", context.getString(R.string.menu), okHint)
    }
}

/** Writes one line with the same keys as the terminal. [check] says what is wrong with it, or null. */
class LineView(
    context: Context, private val title: String, private val note: String, initial: String,
    private val check: (String) -> String?, private val done: (String) -> Unit, private val back: () -> Unit,
) : Screen(context), KeyPad.Sink {
    private val line = StringBuilder(initial)
    private var at = line.length
    private var wrong = ""
    private val pad = KeyPad(this, PAGES.filter { it.first.startsWith("Symbols") }, this)

    override fun type(text: String) {
        if (line.length + text.length > 500) return
        line.insert(at, text)
        at += text.length
        wrong = ""
    }

    override fun special(key: Special, ctrl: Boolean, alt: Boolean) = Unit
    override fun pound() = pad.tap.nextMode()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        if (pad.down(keyCode, event)) return true
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { pad.settle(); at = maxOf(0, at - 1) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { pad.settle(); at = minOf(line.length, at + 1) }
            KeyEvent.KEYCODE_DPAD_UP -> { pad.settle(); at = 0 }
            KeyEvent.KEYCODE_DPAD_DOWN -> { pad.settle(); at = line.length }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                pad.settle()
                val text = line.toString().trim()
                val problem = check(text)
                if (problem == null) done(text) else wrong = problem
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DEL -> when {
                pad.tap.cancel() -> Unit
                at > 0 -> line.deleteCharAt(--at)
                first && line.isEmpty() -> back() // holding Back empties the line and stops there
            }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) back()
            else -> {
                val c = event.unicodeChar
                if (c < 32) return super.onKeyDown(keyCode, event)
                pad.settle()
                type(String(Character.toChars(c)))
            }
        }
        invalidate()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent) = pad.up(keyCode) || super.onKeyUp(keyCode, event)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        text.textSize = height * 0.047f
        text.color = DIM
        var y = bar + edge
        if (note.isNotEmpty()) y = paragraph(canvas, note, edge, y, 5) + edge
        text.typeface = Typeface.MONOSPACE
        text.textSize = height * 0.055f
        text.color = Color.WHITE
        val waiting = pad.tap.pending?.toString() ?: ""
        // The cursor is a line below the letter that still can change, or a bar.
        val shown = line.substring(0, at) + (if (waiting.isEmpty()) "▏" else waiting + "\u0332") + line.substring(at)
        y = paragraph(canvas, shown, edge, y, 7) + edge
        text.typeface = Typeface.DEFAULT
        text.textSize = height * 0.047f
        if (wrong.isNotEmpty()) {
            text.color = SELECTED
            paragraph(canvas, "! $wrong", edge, y, 5)
        }
        text.color = DIM
        text.textSize = bar * 0.55f
        text.write(canvas, context.getString(R.string.line_keys, pad.tap.mode.label), width / 2f, height - bar * 1.5f, Paint.Align.CENTER)
        bars(canvas, title, "", context.getString(R.string.menu_cancel), context.getString(if (pad.open) R.string.ok_take else R.string.ok_done))
        val unit = height * 0.075f
        pad.draw(canvas, height - bar - pad.height(unit) - 4, width.toFloat(), unit)
    }
}

/** Offers the Linux tools, and shows how far installing them is. */
class SetupView(context: Context, private val start: () -> Unit, private val later: () -> Unit, private val menu: () -> Unit) : Screen(context) {
    var install: Linux.Install? = null
        set(value) {
            field = value
            invalidate()
        }
    private val waiting get() = install == null || install?.problem != null

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.repeatCount > 0) return true
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (waiting) start()
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DEL -> later()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> menu()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        text.color = Color.WHITE
        text.textSize = height * 0.05f
        val current = install
        val problem = current?.problem
        var y = bar + edge
        if (current == null) paragraph(canvas, context.getString(R.string.setup_text, ARCHIVE_MB), edge, y)
        else {
            for (step in Linux.Step.entries.dropLast(1)) {
                val mark = when { step < current.step -> "✓"; step > current.step -> "·"; problem != null -> "!"; else -> "►" }
                text.typeface = if (step == current.step) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                text.color = if (step == current.step) Color.WHITE else DIM
                val name = context.getString(when (step) {
                    Linux.Step.DOWNLOAD -> R.string.step_download
                    Linux.Step.UNPACK -> R.string.step_unpack
                    Linux.Step.PREPARE -> R.string.step_prepare
                    else -> R.string.step_packages
                })
                text.write(canvas, mark, edge, y + bar / 2, Paint.Align.LEFT)
                text.write(canvas, name, edge * 4, y + bar / 2, Paint.Align.LEFT)
                y += bar
            }
            text.typeface = Typeface.DEFAULT
            text.color = Color.WHITE
            y += edge
            if (problem == null) {
                if (current.part > 0) {
                    fill.color = HEADER
                    canvas.drawRect(edge, y, width - edge, y + bar * 0.6f, fill)
                    fill.color = SELECTED
                    canvas.drawRect(edge, y, edge + (width - 2 * edge) * current.part.coerceAtMost(1f), y + bar * 0.6f, fill)
                    y += bar
                    if (current.step == Linux.Step.DOWNLOAD) paragraph(canvas, context.getString(R.string.of_mb, (current.part * ARCHIVE_MB).toInt(), ARCHIVE_MB), edge, y)
                } else {
                    text.color = DIM
                    text.textSize = height * 0.042f
                    paragraph(canvas, current.detail, edge, y, 4)
                }
            } else paragraph(canvas, context.getString(when (problem) {
                Linux.Problem.CONNECTION -> R.string.no_connection
                Linux.Problem.DAMAGED -> R.string.damaged
                Linux.Problem.SPACE -> R.string.no_space
                Linux.Problem.OTHER -> R.string.setup_failed
            }) + if (current.detail.isEmpty()) "" else "\n\n(${current.detail})", edge, y)
        }
        bars(canvas, context.getString(R.string.setup), "", context.getString(R.string.menu),
            context.getString(if (current == null) R.string.ok_get else if (problem != null) R.string.ok_retry else R.string.back_stop))
    }
}
