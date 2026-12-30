package io.github.djmcc34.qrreader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.KeyEvent
import android.view.View

/** Everything drawn over the camera, on a 240x320 grid, and what the keys do to it. */
@SuppressLint("ViewConstructor")
class ScreenView(context: Context, private val host: Host) : View(context) {
    interface Host {
        fun ok() // OK on the camera screen
        fun open(link: String)
        fun copy(text: String)
        fun changed() // the camera may need to start or stop
    }

    private enum class Panel { NONE, MENU, HELP }

    /** The code that was read; null while looking for one. */
    var text: String? = null
        private set

    /** Why the camera isn't showing, or null when it is. */
    var problem: String? = null
        set(value) {
            field = value
            invalidate()
        }

    private var panel = Panel.NONE
    private var row = 0
    private var scroll = 0
    private var note: String? = null
    private var body: StaticLayout? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bodyHeight = 320 - TOP - BOTTOM

    fun show(found: String?) {
        text = found
        panel = Panel.NONE
        scroll = 0
        note = null
        body = found?.let { layout(it, 16f) }
        invalidate()
        host.changed()
    }

    fun say(message: String) {
        note = message
        invalidate()
    }

    /** Back, one step. False when there is nothing left to close. */
    fun back(): Boolean {
        if (panel != Panel.NONE) {
            panel = Panel.NONE
            scroll = 0
            invalidate()
        } else if (text != null) {
            show(null)
        } else {
            return false
        }
        return true
    }

    private fun items() = if (text == null) listOf("Help") else listOf("Copy", "Scan again", "Help")

    fun key(code: Int): Boolean {
        val up = code == KeyEvent.KEYCODE_DPAD_UP
        val down = code == KeyEvent.KEYCODE_DPAD_DOWN
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
        val soft = code == KeyEvent.KEYCODE_SOFT_LEFT || code == KeyEvent.KEYCODE_SOFT_RIGHT ||
            code == KeyEvent.KEYCODE_MENU
        if (!up && !down && !ok && !soft) return false
        val found = text
        when {
            soft -> {
                if (panel == Panel.NONE) {
                    panel = Panel.MENU
                    row = 0
                } else {
                    panel = Panel.NONE
                }
                scroll = 0
            }
            panel == Panel.MENU -> when {
                up -> row = (row + items().size - 1) % items().size
                down -> row = (row + 1) % items().size
                else -> choose(items()[row])
            }
            up -> scroll -= STEP
            down -> scroll += STEP
            panel == Panel.HELP -> Unit
            found == null -> host.ok()
            else -> linkOf(found)?.let { host.open(it) } ?: host.copy(found)
        }
        invalidate()
        return true
    }

    private fun choose(item: String) {
        panel = Panel.NONE
        when (item) {
            "Copy" -> text?.let { host.copy(it) }
            "Scan again" -> show(null)
            "Help" -> {
                panel = Panel.HELP
                scroll = 0
            }
        }
    }

    private fun layout(s: String, size: Float): StaticLayout {
        words.textSize = size
        return StaticLayout.Builder.obtain(s, 0, s.length, TextPaint(words), 224)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()
    }

    private val help by lazy { layout(HELP, 15f) }

    override fun onDraw(canvas: Canvas) {
        canvas.scale(width / 240f, height / 320f)
        val found = text
        when {
            panel == Panel.HELP -> page(canvas, "Help", help, "Back: close")
            found != null -> body?.let {
                val link = linkOf(found)
                page(canvas, if (link != null) "Web link" else "Text", it, note ?: if (link != null) "OK: open link" else "OK: copy")
            }
            else -> {
                if (problem != null) canvas.drawColor(Color.BLACK)
                bar(canvas, 320 - BOTTOM, problem ?: "Point at a QR code", if (problem != null) "OK: try again" else "Soft key: menu")
            }
        }
        if (panel == Panel.MENU) menu(canvas)
    }

    private fun page(canvas: Canvas, title: String, content: StaticLayout, hint: String) {
        canvas.drawColor(Color.BLACK)
        scroll = scroll.coerceIn(0, maxOf(0, content.height - bodyHeight))
        canvas.save()
        canvas.clipRect(0, TOP, 240, 320 - BOTTOM)
        canvas.translate(8f, (TOP - scroll).toFloat())
        content.draw(canvas)
        canvas.restore()
        label(canvas, title, 24f, 18f, Color.YELLOW)
        val more = when {
            scroll < content.height - bodyHeight -> "Down: more"
            scroll > 0 -> "Up: back to top"
            else -> "Soft key: menu"
        }
        bar(canvas, 320 - BOTTOM, hint, if (panel == Panel.HELP && content.height <= bodyHeight) "" else more)
    }

    private fun bar(canvas: Canvas, top: Int, main: String, small: String) {
        paint.color = 0xCC000000.toInt()
        canvas.drawRect(0f, top.toFloat(), 240f, 320f, paint)
        label(canvas, main, top + 18f, 16f, Color.WHITE)
        label(canvas, small, top + 36f, 13f, Color.LTGRAY)
    }

    private fun menu(canvas: Canvas) {
        val items = items()
        val top = 264f - items.size * 30
        paint.color = 0xFF202020.toInt()
        canvas.drawRect(20f, top - 8, 220f, 272f, paint)
        items.forEachIndexed { i, item ->
            if (i == row) {
                paint.color = Color.WHITE
                canvas.drawRect(26f, top + i * 30, 214f, top + i * 30 + 28, paint)
            }
            label(canvas, item, top + i * 30 + 20, 16f, if (i == row) Color.BLACK else Color.WHITE)
        }
    }

    private fun label(canvas: Canvas, s: String, baseline: Float, size: Float, color: Int) {
        paint.color = color
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(s, 120f, baseline, paint)
    }

    private companion object {
        const val TOP = 34
        const val BOTTOM = 44
        const val STEP = 40
        const val HELP = "Hold the phone so the whole code is on the screen, about a hand's length or more away. " +
            "Too close and it blurs. Use good light and hold still.\n\n" +
            "When a code is read:\n" +
            "OK opens a web link, or copies other text. Check the address before you open it.\n" +
            "Up and Down scroll long text.\n" +
            "Back scans again.\n\n" +
            "The soft keys open the menu.\n\n" +
            "Codes are read with ZXing, Apache License 2.0."
    }
}
