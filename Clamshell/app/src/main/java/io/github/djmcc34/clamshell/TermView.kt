package io.github.djmcc34.clamshell

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.View
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalRenderer
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.write

/** The terminal and its keys. */
class TermView(context: Context, private val keys: Keys) : View(context), KeyPad.Sink {
    interface Keys {
        fun commands()
        fun menu()

        /** Leaves the app; the session goes on. */
        fun leave()

        /** OK or Back after the session has ended. */
        fun again()
        fun close()
    }

    var session: TerminalSession? = null
        set(value) {
            field = value
            top = 0
            fit()
        }

    /** The height of a letter in pixels. */
    var letters = 0
        set(value) {
            if (field == value) return
            field = value
            renderer = TerminalRenderer(value, Typeface.MONOSPACE)
            fit()
        }
    val columns get() = (width / renderer.fontWidth).toInt()

    private lateinit var renderer: TerminalRenderer
    private val pad = KeyPad(this, PAGES, this)
    private var top = 0 // 0 is the end, below it are the lines that scrolled away
    private var backHeld = false
    private val fill = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val bar get() = height * 0.075f

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        contentDescription = context.getString(R.string.terminal)
    }

    private fun fit() {
        val session = session ?: return
        if (width == 0 || letters == 0) return
        val rows = ((height - bar - 2) / renderer.fontLineSpacing).toInt()
        val emulator = session.emulator
        if (emulator == null || emulator.mColumns != columns || emulator.mRows != rows) session.updateSize(columns, rows, renderer.fontWidth.toInt(), renderer.fontLineSpacing)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = fit()

    fun changed() {
        val emulator = session?.emulator ?: return
        // While looking back, the text stays where it is.
        if (top < 0) top = (top - emulator.scrollCounter).coerceAtLeast(-emulator.screen.activeTranscriptRows)
        emulator.clearScrollCounter()
        invalidate()
    }

    /** What can be seen now, as text. */
    fun visibleText(): String {
        val emulator = session?.emulator ?: return ""
        return emulator.getSelectedText(0, top, emulator.mColumns, top + emulator.mRows - 1).trimEnd()
    }

    // === SECTION: Keys ===

    override fun type(text: String) {
        top = 0
        session?.write(text)
    }

    /** Puts [text] on the command line. */
    fun put(text: String) {
        pad.settle()
        type(text)
    }

    override fun special(key: Special, ctrl: Boolean, alt: Boolean) {
        val code = when (key) {
            Special.UP -> KeyEvent.KEYCODE_DPAD_UP
            Special.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            Special.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            Special.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            Special.HOME -> KeyEvent.KEYCODE_MOVE_HOME
            Special.END -> KeyEvent.KEYCODE_MOVE_END
            Special.PAGE_UP -> KeyEvent.KEYCODE_PAGE_UP
            Special.PAGE_DOWN -> KeyEvent.KEYCODE_PAGE_DOWN
            Special.DELETE -> KeyEvent.KEYCODE_FORWARD_DEL
            Special.INSERT -> KeyEvent.KEYCODE_INSERT
            Special.CTRL, Special.ALT -> return
            else -> KeyEvent.KEYCODE_F1 + (key.ordinal - Special.F1.ordinal)
        }
        send(code, ctrl, alt)
    }

    private fun send(keyCode: Int, ctrl: Boolean, alt: Boolean) {
        val emulator = session?.emulator ?: return
        val mods = (if (ctrl) KeyHandler.KEYMOD_CTRL else 0) or (if (alt) KeyHandler.KEYMOD_ALT else 0)
        KeyHandler.getCode(keyCode, mods, emulator.isCursorKeysApplicationMode, emulator.isKeypadApplicationMode)?.let(::type)
    }

    override fun pound() = keys.commands()

    private fun scroll(up: Boolean) {
        val emulator = session?.emulator ?: return
        val step = (emulator.mRows / 2).coerceAtLeast(1)
        top = (if (up) top - step else top + step).coerceIn(-emulator.screen.activeTranscriptRows, 0)
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        if (keyCode == KeyEvent.KEYCODE_BACK && first) backHeld = pad.open // then this press only closes the page
        if (pad.down(keyCode, event)) return true
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                pad.settle()
                send(keyCode, ctrl = false, alt = false)
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (Shell.running) {
                    pad.settle()
                    type("\r")
                } else keys.again()
            }
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> scroll(keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) {
                pad.settle()
                keys.menu()
            }
            KeyEvent.KEYCODE_BACK -> if (event.repeatCount == 1 && !backHeld) {
                backHeld = true
                keys.leave()
            }
            KeyEvent.KEYCODE_DEL -> erase()
            else -> {
                val c = event.unicodeChar // a keyboard connected to the phone
                if (c == 0) return super.onKeyDown(keyCode, event)
                pad.settle()
                type(String(Character.toChars(c)))
            }
        }
        return true
    }

    private fun erase() = when {
        !Shell.running -> keys.close()
        pad.tap.cancel() -> invalidate()
        top < 0 -> { top = 0; invalidate() }
        else -> type("\u007f")
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (!backHeld && !event.isCanceled) erase()
            backHeld = false
            return true
        }
        return pad.up(keyCode) || keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || super.onKeyUp(keyCode, event)
    }

    // === SECTION: Drawing ===

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val emulator = session?.emulator
        if (emulator != null) {
            renderer.render(emulator, canvas, top, -1, -1, -1, -1)
            val line = renderer.fontLineSpacing.toFloat()
            val y = 2 + (emulator.cursorRow - top) * line
            pad.tap.pending?.let {
                // The letter that can still change, on the cursor
                val x = emulator.cursorCol * renderer.fontWidth
                fill.color = SELECTED
                canvas.drawRect(x, y, x + renderer.fontWidth, y + line, fill)
                letter.textSize = letters.toFloat()
                letter.color = Color.BLACK
                canvas.drawText(it.toString(), x, y + line * 0.8f, letter)
            }
            val unit = height * 0.075f
            pad.draw(canvas, if (y > height * 0.45f) 2f else height - bar - pad.height(unit) - 4, width.toFloat(), unit)
        }
        drawBar(canvas)
    }

    private fun drawBar(canvas: Canvas) {
        val y = height - bar / 2
        fill.color = HEADER
        canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), fill)
        text.textSize = bar * 0.56f
        text.typeface = Typeface.DEFAULT
        text.color = Color.WHITE
        val edge = width * 0.02f
        text.write(canvas, context.getString(R.string.menu), edge, y, Paint.Align.LEFT)
        text.write(canvas, context.getString(when {
            pad.open -> R.string.ok_take
            !Shell.running -> R.string.ok_new
            else -> R.string.ok_enter
        }), width - edge, y, Paint.Align.RIGHT)
        val held = (if (pad.ctrl) "Ctrl+" else "") + if (pad.alt) "Alt+" else ""
        val middle = when {
            pad.tap.pending != null -> held + pad.tap.choices.replace(pad.tap.pending.toString(), "[${pad.tap.pending}]")
            held.isNotEmpty() -> held
            !Shell.running -> context.getString(R.string.back_close)
            top < 0 -> context.getString(R.string.back_end)
            else -> "* keys  # cmds  ${pad.tap.mode.label}"
        }
        text.color = if (pad.tap.pending != null || held.isNotEmpty()) SELECTED else DIM
        text.write(canvas, middle, width * 0.46f, y, Paint.Align.CENTER)
    }
}
