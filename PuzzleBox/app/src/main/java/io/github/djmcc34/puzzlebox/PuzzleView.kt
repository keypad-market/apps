package io.github.djmcc34.puzzlebox

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

private const val BAR = 24
/** Squares smaller than this can't be read on this screen. */
const val SMALLEST_TILE = 20

/** The puzzle between a title bar and a line that says what the keys do right now. */
class PuzzleView(context: Context, private val puzzle: Puzzle) : View(context) {
    val board = Board()
    var handle = 0L
        private set
    var busy = true
    var onChange: () -> Unit = {}
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private var lastFrame = 0L
    private val frame = object : Runnable {
        override fun run() {
            if (handle == 0L || busy) return
            val now = System.nanoTime()
            Engine.tick(handle, minOf(0.1f, (now - lastFrame) / 1e9f))
            lastFrame = now
            invalidate()
            if (Engine.state(handle) and Engine.MOVING != 0) postOnAnimation(this)
        }
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    /** The size of the area for the puzzle. */
    fun space() = Pair(width - 2, height - 2 * BAR * width / 240 - 2)

    fun show(ready: Long) {
        handle = ready
        busy = false
        fit()
    }

    fun fit() {
        if (handle == 0L || busy || width == 0) return
        val (w, h) = space()
        val size = Engine.resize(handle, w, h)
        board.resize(size[0], size[1])
        Engine.redraw(handle)
        invalidate()
    }

    fun close() {
        removeCallbacks(frame)
        if (handle != 0L) Engine.close(handle)
        handle = 0
    }

    fun press(key: Int) {
        if (handle == 0L || busy) return
        Engine.key(handle, key)
        changed()
    }

    /** Call after anything that can change the puzzle. */
    fun changed() {
        removeCallbacks(frame)
        lastFrame = System.nanoTime()
        frame.run()
        onChange()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = fit()

    override fun onDraw(canvas: Canvas) {
        val unit = width / 240f
        canvas.drawColor(Color.rgb(217, 217, 217))
        val bar = BAR * unit
        text.color = Color.rgb(27, 34, 48)
        canvas.drawRect(0f, 0f, width.toFloat(), bar, text)
        canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), text)
        if (busy || handle == 0L) {
            write(canvas, context.getString(puzzle.title), 6 * unit, bar / 2, 16 * unit, Paint.Align.LEFT, Color.WHITE)
            write(canvas, context.getString(R.string.making), width / 2f, height / 2f, 18 * unit, Paint.Align.CENTER, Color.BLACK)
            return
        }
        val top = bar + (height - 2 * bar - board.picture.height) / 2
        canvas.drawBitmap(board.picture, (width - board.picture.width) / 2f, top, null)
        val state = Engine.state(handle)
        val news = when {
            state and Engine.SOLVED != 0 -> context.getString(R.string.solved)
            state and Engine.LOST != 0 -> context.getString(R.string.lost)
            else -> board.message
        }
        val name = context.getString(puzzle.title)
        write(canvas, name, 6 * unit, bar / 2, 16 * unit, Paint.Align.LEFT, Color.WHITE)
        val room = width - 18 * unit - text.measureText(name)
        write(canvas, news, width - 6 * unit, bar / 2, 13 * unit, Paint.Align.RIGHT, Color.WHITE, room)
        write(canvas, hint(state), width / 2f, height - bar / 2, 13 * unit, Paint.Align.CENTER, Color.WHITE, width - 8 * unit)
    }

    private fun hint(state: Int): String {
        if (state and Engine.SOLVED != 0) return context.getString(R.string.hint_solved)
        val select = Engine.label(handle, Engine.SELECT)
        val mark = Engine.label(handle, Engine.SELECT2)
        return listOfNotNull(
            when {
                puzzle == Puzzle.TOWERS -> context.getString(R.string.hint_towers)
                // The engine names no keys for these, so say what they are.
                puzzle == Puzzle.INERTIA -> context.getString(R.string.hint_inertia)
                select.isEmpty() && puzzle == Puzzle.DOMINOSA -> context.getString(R.string.hint_dominosa)
                select.isEmpty() && puzzle == Puzzle.UNRULY -> context.getString(R.string.hint_unruly)
                select.isEmpty() -> null
                puzzle.digits == Digits.NUMBERS -> "OK $select"
                else -> "5 $select"
            },
            if (mark.isEmpty() || mark == select || puzzle == Puzzle.TOWERS) null else "* $mark",
            if (state and Engine.CAN_UNDO != 0) context.getString(R.string.hint_undo) else null,
            context.getString(R.string.hint_menu),
        ).joinToString("   ")
    }

    private fun write(canvas: Canvas, s: String, x: Float, centerY: Float, size: Float, align: Paint.Align, color: Int, room: Float = Float.MAX_VALUE) {
        text.textAlign = align
        text.textSize = size
        text.color = color
        val wide = text.measureText(s)
        if (wide > room) text.textSize = size * room / wide
        canvas.drawText(s, x, centerY - (text.ascent() + text.descent()) / 2, text)
    }
}
