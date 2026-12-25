package io.github.djmcc34.dailyword

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import java.time.LocalDate

private val BACKGROUND = Color.parseColor("#101820")
private val EMPTY = Color.parseColor("#48647C")
private val HIT = Color.parseColor("#1565C0")
private val PRESENT = Color.parseColor("#F57C00")
private val DIM = Color.parseColor("#8A97A3")
private val HIGHLIGHT = Color.parseColor("#FFD600")

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class GameView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("dailyword", Context.MODE_PRIVATE)
    private val answers = words(R.raw.answers)
    private val allowed = words(R.raw.allowed).toHashSet()

    private val stats = prefs.getString("stats", null)?.let { Stats.load(it) } ?: Stats()
    private var daily = prefs.getString("daily", null)?.let { Round.load(it) } ?: newDaily()
    private var practice = prefs.getString("practice", null)?.let { Round.load(it) } ?: newPractice()
    private var practicing = false
    private val round get() = if (practicing) practice else daily
    private var message: String? = null

    private val redraw = Runnable { invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private fun raw(id: Int) = resources.openRawResource(id).bufferedReader().use { it.readText() }
    private fun words(id: Int) = raw(id).trim().split("\n")

    private fun today() = LocalDate.now().toEpochDay()
    private fun newDaily() = today().let { Round(dailyAnswer(answers, it), it) }
    private fun newPractice() = Round(answers.random(), Round.PRACTICE)

    /** Moves on to today's word. Called whenever the game comes back on screen. */
    fun checkDate() {
        if (daily.day != today()) daily = newDaily()
        invalidate()
    }

    private fun save() = prefs.edit()
        .putString("daily", daily.save())
        .putString("practice", practice.save())
        .putString("stats", stats.save())
        .apply()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val typing = round.typing
        val now = SystemClock.uptimeMillis()
        val action: () -> Unit = when (keyCode) {
            in KeyEvent.KEYCODE_2..KeyEvent.KEYCODE_9 -> ({
                if (!round.over) typing.tap(keyCode - KeyEvent.KEYCODE_0, now)
                removeCallbacks(redraw)
                postDelayed(redraw, Typing.LOCK_MS)
            })
            KeyEvent.KEYCODE_DPAD_RIGHT -> typing::lock
            KeyEvent.KEYCODE_STAR -> typing::delete
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> ::enter
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> ::showMenu
            else -> return super.onKeyDown(keyCode, event)
        }
        if (event.repeatCount == 0) {
            message = null
            action()
            save()
            invalidate()
        }
        return true
    }

    private fun enter() {
        val round = round
        if (round.over) {
            if (practicing) practice = newPractice() else showStats()
            return
        }
        round.typing.lock()
        val word = round.typing.text
        when {
            word.length < LETTERS -> message = context.getString(R.string.too_short)
            word !in allowed -> message = context.getString(R.string.unknown)
            else -> {
                round.enter()
                if (round.over && !practicing) stats.record(round)
            }
        }
    }

    private fun showMenu() {
        val items = listOf(if (practicing) R.string.daily else R.string.practice, R.string.stats, R.string.help, R.string.word_lists)
        AlertDialog.Builder(context).setItems(items.map { context.getString(it) }.toTypedArray()) { _, item ->
            when (item) {
                0 -> {
                    practicing = !practicing
                    checkDate()
                }
                1 -> showStats()
                2 -> showText(context.getString(R.string.help_text))
                3 -> showText(raw(R.raw.licenses))
            }
        }.show()
    }

    private fun showStats() {
        val most = maxOf(1, stats.wins.max())
        val bars = stats.wins.withIndex().joinToString("\n") { (i, n) -> "${i + 1} ${"█".repeat(n * 8 / most)} $n" }
        val won = stats.wins.sum()
        showText(
            context.getString(R.string.stats_text, won + stats.losses, won, stats.streak(today()), stats.bestStreak, bars),
        )
    }

    private fun showText(body: String) {
        AlertDialog.Builder(context).setMessage(body).setPositiveButton(R.string.ok, null).show()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val top = height * 0.075f
        val pitch = height * 0.115f
        val cell = pitch * 0.94f
        val left = (width - pitch * LETTERS + pitch - cell) / 2
        drawStatus(canvas, top)

        val round = round
        val cycling = round.typing.cycling(SystemClock.uptimeMillis())
        for (row in 0 until TRIES) {
            val guess = round.guesses.getOrNull(row)
            val marks = guess?.let { score(it, round.answer) }
            val word = guess ?: if (row == round.guesses.size) round.typing.text else ""
            for (col in 0 until LETTERS) {
                val x = left + col * pitch + cell / 2
                val y = top + row * pitch + cell / 2
                if (marks == null) {
                    val live = cycling != null && row == round.guesses.size && col == word.length - 1
                    line.color = if (live) HIGHLIGHT else EMPTY
                    line.strokeWidth = cell * if (live) 0.12f else 0.05f
                    val r = cell / 2 - line.strokeWidth / 2
                    canvas.drawRect(x - r, y - r, x + r, y + r, line)
                }
                word.getOrNull(col)?.let { drawLetter(canvas, it, marks?.get(col), x, y, cell) }
            }
        }
        drawAlphabet(canvas, top + pitch * TRIES, pitch * 0.56f)
        drawFooter(canvas)
    }

    /** Right spot is a filled square, wrong spot a filled circle, not in the word a dim bare letter. */
    private fun drawLetter(canvas: Canvas, letter: Char, mark: Mark?, x: Float, y: Float, size: Float) {
        val r = size / 2
        when (mark) {
            Mark.HIT -> {
                fill.color = HIT
                canvas.drawRect(x - r, y - r, x + r, y + r, fill)
            }
            Mark.PRESENT -> {
                fill.color = PRESENT
                canvas.drawCircle(x, y, r, fill)
            }
            else -> {}
        }
        text.color = when (mark) {
            Mark.PRESENT -> Color.BLACK
            Mark.MISS -> DIM
            else -> Color.WHITE
        }
        text.textSize = size * 0.72f
        drawCentered(canvas, letter.uppercase(), x, y)
    }

    private fun drawAlphabet(canvas: Canvas, top: Float, rowHeight: Float) {
        val letters = round.letters()
        val pitch = width / 13f
        for (i in 0 until 26) {
            val letter = 'a' + i
            val x = (i % 13 + 0.5f) * pitch
            val y = top + (i / 13 + 0.5f) * rowHeight
            val size = minOf(pitch, rowHeight) * 0.96f
            drawLetter(canvas, letter, letters[letter], x, y, size)
            if (letters[letter] == Mark.MISS) {
                line.color = DIM
                line.strokeWidth = size * 0.1f
                canvas.drawLine(x - size * 0.4f, y, x + size * 0.4f, y, line)
            }
        }
    }

    private fun drawStatus(canvas: Canvas, height: Float) {
        val round = round
        val cycling = round.typing.cycling(SystemClock.uptimeMillis())
        text.textSize = height * 0.72f
        text.color = HIGHLIGHT
        val status = when {
            cycling != null -> return drawCycling(canvas, cycling, round.typing.text.last(), height)
            message != null -> message!!
            round.won -> context.getString(R.string.won, round.guesses.size)
            round.over -> context.getString(R.string.lost, round.answer.uppercase())
            else -> {
                text.color = Color.WHITE
                context.getString(if (practicing) R.string.practice else R.string.daily)
            }
        }
        drawCentered(canvas, status, width / 2f, height / 2)
    }

    private fun drawCycling(canvas: Canvas, letters: String, current: Char, height: Float) {
        for ((i, letter) in letters.withIndex()) {
            val x = width / 2f + (i - (letters.length - 1) / 2f) * height * 1.2f
            if (letter == current) {
                fill.color = HIGHLIGHT
                canvas.drawRect(x - height * 0.5f, height * 0.04f, x + height * 0.5f, height * 0.96f, fill)
            }
            text.color = if (letter == current) Color.BLACK else Color.WHITE
            drawCentered(canvas, letter.uppercase(), x, height / 2)
        }
    }

    private fun drawFooter(canvas: Canvas) {
        val pad = width * 0.03f
        val y = height * 0.962f
        text.color = Color.WHITE
        text.textSize = height * 0.054f
        val center = when {
            !round.over -> R.string.enter
            practicing -> R.string.ok_next
            else -> R.string.ok_stats
        }
        drawCentered(canvas, context.getString(center), width / 2f, y)
        text.textAlign = Paint.Align.LEFT
        drawCentered(canvas, context.getString(R.string.menu), pad, y)
        text.textAlign = Paint.Align.RIGHT
        drawCentered(canvas, context.getString(R.string.delete), width - pad, y)
        text.textAlign = Paint.Align.CENTER
    }

    private fun drawCentered(canvas: Canvas, s: String, x: Float, y: Float) {
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
