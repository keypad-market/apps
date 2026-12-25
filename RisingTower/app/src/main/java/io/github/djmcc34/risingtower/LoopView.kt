package io.github.djmcc34.risingtower

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import kotlin.math.roundToInt

const val STEP = 1f / 60f

/** Drawing units across the screen; everything is scaled from them to the view's real width. */
const val UNITS = 240f

/** Ignores keys this long after a run ends, so a late press doesn't skip the result. */
private const val OVER_LOCK_MS = 700

/** Frame loop, pausing, held keys, menu and scores. The game itself is in the subclass. */
abstract class LoopView(context: Context, name: String) : View(context), Choreographer.FrameCallback {
    protected val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    protected var scores = Scores.load(prefs.getString("scores", "")!!)
    protected var bestExtra = prefs.getInt("bestExtra", 0)

    protected var running = false
        private set
    protected var left = false
    protected var right = false
    protected var up = false
    protected var down = false

    private var lastFrame = 0L
    private var overAt = 0L
    private val buffer = CharArray(48)
    private var length = 0

    protected val fill = Paint()
    protected val sprite = Paint()
    protected val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    /** Screen height in drawing units. */
    protected var tall = 320f

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    protected abstract val over: Boolean
    protected abstract val started: Boolean

    /** Advances the game by exactly [STEP]. */
    protected abstract fun step()
    protected abstract fun render(canvas: Canvas)

    /** A key press while playing, other than pause and menu. Held keys are also in left, right, up and down. */
    protected abstract fun press(keyCode: Int)
    protected abstract fun newRun()
    protected abstract fun saveRun()
    protected abstract fun scoreLine(score: Score): String
    protected abstract fun bestLine(): String

    fun pause() {
        if (running) {
            running = false
            keepScreenOn = false
            Choreographer.getInstance().removeFrameCallback(this)
        }
        releaseKeys()
        saveRun()
        invalidate()
    }

    private fun play() {
        if (over || !started) newRun()
        releaseKeys()
        running = true
        keepScreenOn = true
        lastFrame = 0
        Choreographer.getInstance().postFrameCallback(this)
    }

    protected fun finish(score: Score) {
        scores = scores.add(score)
        bestExtra = maxOf(bestExtra, score.extra)
        prefs.edit().putString("scores", scores.save()).putInt("bestExtra", bestExtra).apply()
        saveRun()
    }

    private fun releaseKeys() {
        left = false
        right = false
        up = false
        down = false
    }

    override fun doFrame(now: Long) {
        if (!running) return
        // Whole steps per frame: at 60 Hz that is one each, so motion has no jitter.
        val steps = if (lastFrame == 0L) 1 else ((now - lastFrame) * 60e-9).roundToInt().coerceIn(1, 4)
        lastFrame = now
        for (i in 0 until steps) if (!over) step()
        if (over) {
            overAt = SystemClock.uptimeMillis()
            pause()
        } else {
            invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) pause()
    }

    private fun hold(keyCode: Int, held: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> left = held
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> right = held
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> up = held
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> down = held
            else -> return false
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent) = hold(keyCode, false) || super.onKeyUp(keyCode, event)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (running) pause() else tryPlay()
            }
            KeyEvent.KEYCODE_5 -> if (first) {
                if (running) press(keyCode) else tryPlay()
            }
            else -> {
                val direction = hold(keyCode, running)
                if (!direction && keyCode !in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_POUND) {
                    return super.onKeyDown(keyCode, event)
                }
                if (first && running) press(keyCode)
            }
        }
        return true
    }

    private fun tryPlay() {
        if (!over || SystemClock.uptimeMillis() - overAt > OVER_LOCK_MS) play()
    }

    private fun showMenu() {
        pause()
        val items = arrayOf(
            context.getString(R.string.new_run),
            context.getString(R.string.help),
            context.getString(R.string.scores),
        )
        AlertDialog.Builder(context).setItems(items) { _, item ->
            when (item) {
                0 -> confirmNew()
                1 -> show(R.string.help, context.getString(R.string.help_text))
                2 -> show(R.string.scores, scoreText())
            }
        }.show()
    }

    private fun scoreText(): String {
        if (scores.list.isEmpty()) return context.getString(R.string.no_scores)
        val lines = scores.list.mapIndexed { i, score -> "${i + 1}.  ${scoreLine(score)}" }
        return (lines + "" + bestLine()).joinToString("\n")
    }

    private fun show(title: Int, message: String) {
        AlertDialog.Builder(context).setTitle(title).setMessage(message)
            .setPositiveButton(R.string.ok, null).show()
    }

    private fun confirmNew() {
        if (over || !started) return play()
        AlertDialog.Builder(context)
            .setMessage(R.string.confirm_lose)
            .setPositiveButton(R.string.yes) { _, _ ->
                newRun()
                play()
            }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w > 0) tall = h * UNITS / w
    }

    override fun onDraw(canvas: Canvas) {
        val scale = width / UNITS
        canvas.scale(scale, scale)
        render(canvas)
    }

    // Text goes through one reused buffer, so drawing numbers creates no garbage.
    fun clear(): LoopView {
        length = 0
        return this
    }

    fun add(s: String): LoopView {
        s.toCharArray(buffer, length)
        length += s.length
        return this
    }

    fun add(number: Int): LoopView {
        var rest = maxOf(0, number)
        var digits = 1
        var limit = 10L
        while (rest >= limit) {
            digits++
            limit *= 10
        }
        for (i in length + digits - 1 downTo length) {
            buffer[i] = '0' + rest % 10
            rest /= 10
        }
        length += digits
        return this
    }

    /** Draws the buffer with its capitals centered on [centerY]. */
    fun write(canvas: Canvas, x: Float, centerY: Float, size: Float, color: Int, align: Paint.Align) {
        text.textSize = size
        text.color = color
        text.textAlign = align
        canvas.drawText(buffer, 0, length, x, centerY + size * 0.36f, text)
    }

    protected fun panel(canvas: Canvas, title: String, line1: String, line2: String, line3: String) {
        val top = tall / 2 - 62
        fill.color = Color.WHITE
        canvas.drawRect(12f, top, UNITS - 12, top + 124, fill)
        fill.color = INK
        canvas.drawRect(15f, top + 3, UNITS - 15, top + 121, fill)
        clear().add(title).write(canvas, UNITS / 2, top + 24, 24f, Color.WHITE, Paint.Align.CENTER)
        clear().add(line1).write(canvas, UNITS / 2, top + 53, 17f, Color.WHITE, Paint.Align.CENTER)
        clear().add(line2).write(canvas, UNITS / 2, top + 76, 17f, Color.WHITE, Paint.Align.CENTER)
        clear().add(line3).write(canvas, UNITS / 2, top + 103, 16f, GOLD, Paint.Align.CENTER)
    }

    /** Draws [image] with its bottom center at (x, y), each art pixel [pixel] units wide. */
    protected fun stamp(canvas: Canvas, image: Bitmap, x: Float, y: Float, pixel: Float = 2f, mirror: Boolean = false) {
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(if (mirror) -pixel else pixel, pixel)
        canvas.drawBitmap(image, -image.width / 2f, -image.height.toFloat(), sprite)
        canvas.restore()
    }

    companion object {
        val INK = Color.parseColor("#1B2230")
        val GOLD = Color.parseColor("#FFC72C")
    }
}
