package io.github.djmcc34.clamshell

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.write

/** Typing with the number keys, and the pages of keys the phone doesn't have. For the terminal and for the screen where one line is written. */
class KeyPad(private val view: View, private val pages: List<Pair<String, List<Extra>>>, private val sink: Sink) {
    interface Sink {
        fun type(text: String)
        fun special(key: Special, ctrl: Boolean, alt: Boolean)

        /** # was pressed shortly. */
        fun pound()
    }

    val tap = MultiTap()
    var ctrl = false
        private set
    var alt = false
        private set
    private var page = -1
    private var cell = 0
    private var zeroDown = false
    private var held = false
    private val finish = Runnable { emit(tap.finish(SystemClock.uptimeMillis())); view.invalidate() }

    val open get() = page >= 0
    private val fill = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)

    fun close() {
        page = -1
    }

    /** Sends the letter that is still waiting. */
    fun settle() {
        view.removeCallbacks(finish)
        if (zeroDown) space()
        emit(tap.take())
    }

    private fun space() {
        zeroDown = false
        emit(tap.press(0, SystemClock.uptimeMillis()))
    }

    private fun emit(s: String) {
        if (s.isEmpty()) return
        val first = (if (ctrl) ctrl(s[0]) ?: s[0] else s[0]).toString()
        val out = (if (alt) "\u001b" else "") + first + s.substring(1)
        ctrl = false
        alt = false
        sink.type(out)
    }

    fun down(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        if (zeroDown && keyCode != KeyEvent.KEYCODE_0) space()
        if (open) return inPage(keyCode, first)
        when (keyCode) {
            KeyEvent.KEYCODE_0 -> when (event.repeatCount) {
                0 -> { emit(tap.take()); zeroDown = true }
                1 -> { zeroDown = false; emit("0") }
            }
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                view.removeCallbacks(finish)
                val digit = keyCode - KeyEvent.KEYCODE_0
                if (first) emit(tap.press(digit, SystemClock.uptimeMillis()))
                else if (event.repeatCount == 1 && tap.mode != MultiTap.Mode.DIGITS) emit(tap.hold(digit))
                if (tap.pending != null) view.postDelayed(finish, 1010)
            }
            KeyEvent.KEYCODE_STAR -> if (first) {
                settle()
                page = 0
                cell = 0
            }
            KeyEvent.KEYCODE_POUND -> {
                if (first) held = false
                if (event.repeatCount == 1) {
                    settle()
                    held = true
                    tap.nextMode()
                }
            }
            else -> return false
        }
        view.invalidate()
        return true
    }

    fun up(keyCode: Int): Boolean {
        if (keyCode == KeyEvent.KEYCODE_0) {
            if (zeroDown) space()
        } else if (keyCode == KeyEvent.KEYCODE_POUND) {
            if (!held && !open) {
                settle()
                sink.pound()
            }
            held = false
        } else return keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 || keyCode == KeyEvent.KEYCODE_STAR
        view.invalidate()
        return true
    }

    private fun inPage(keyCode: Int, first: Boolean): Boolean {
        val row = cell / 3
        when (keyCode) {
            KeyEvent.KEYCODE_0 -> if (first) choose(9)
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> if (first) choose(keyCode - KeyEvent.KEYCODE_1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) choose(cell)
            KeyEvent.KEYCODE_DPAD_UP -> cell = if (cell == 9) 7 else if (row > 0) cell - 3 else cell
            KeyEvent.KEYCODE_DPAD_DOWN -> cell = if (row == 2) 9 else if (cell < 9) cell + 3 else cell
            KeyEvent.KEYCODE_DPAD_LEFT -> if (cell in 1..8) cell-- else page = Math.floorMod(page - 1, pages.size)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (cell < 8) cell++ else page = (page + 1) % pages.size
            KeyEvent.KEYCODE_STAR -> page = (page + 1) % pages.size
            KeyEvent.KEYCODE_POUND -> if (first) {
                page = Math.floorMod(page - 1, pages.size)
                held = true
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DEL -> if (first) close()
            else -> {
                close()
                return false
            }
        }
        view.invalidate()
        return true
    }

    private fun choose(i: Int) {
        val key = pages[page].second[i]
        close()
        when (key.special) {
            Special.CTRL -> ctrl = !ctrl
            Special.ALT -> alt = !alt
            null -> if (key.send[0] < ' ') sink.type((if (alt) "\u001b" else "") + key.send).also { alt = false; ctrl = false } else emit(key.send)
            else -> {
                sink.special(key.special, ctrl, alt)
                ctrl = false
                alt = false
            }
        }
    }

    /** Draws the open page as the phone's keys are laid out, with its top at [top]. */
    fun draw(canvas: Canvas, top: Float, width: Float, unit: Float) {
        if (!open) return
        val row = unit * 1.15f
        fill.color = Color.WHITE
        canvas.drawRect(0f, top - 2, width, top + height(unit) + 2, fill)
        fill.color = HEADER
        canvas.drawRect(0f, top, width, top + height(unit), fill)
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = unit * 0.6f
        text.color = Color.WHITE
        text.write(canvas, "${pages[page].first}  ${page + 1}/${pages.size}", 6f, top + unit * 0.5f, Paint.Align.LEFT)
        text.typeface = Typeface.DEFAULT
        text.color = DIM
        text.write(canvas, "Back: close", width - 6, top + unit * 0.5f, Paint.Align.RIGHT)
        for (i in 0 until 12) {
            val x = i % 3 * width / 3
            val y = top + unit + i / 3 * row
            val key = when (i) { 9 -> null; 10 -> 9; 11 -> null; else -> i }
            fill.color = if (key == cell) SELECTED else BACKGROUND
            canvas.drawRect(x + 1, y + 1, x + width / 3 - 1, y + row - 1, fill)
            text.typeface = Typeface.DEFAULT
            text.textSize = unit * 0.5f
            text.color = if (key == cell) Color.BLACK else DIM
            text.write(canvas, "123456789*0#"[i].toString(), x + 5, y + row / 2, Paint.Align.LEFT)
            val label = when (i) { 9 -> "next"; 11 -> "before"; else -> pages[page].second[key!!].label }
            val symbol = label.length == 1
            text.typeface = if (key == null) Typeface.DEFAULT else if (symbol) Typeface.MONOSPACE else Typeface.DEFAULT_BOLD
            text.textSize = unit * if (symbol) 0.85f else 0.6f
            if (key != null) text.color = if (key == cell) Color.BLACK else Color.WHITE
            text.write(canvas, label, x + width / 6 + 6, y + row / 2, Paint.Align.CENTER)
        }
    }

    fun height(unit: Float) = unit + 4 * unit * 1.15f
}
