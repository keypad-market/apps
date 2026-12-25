package io.github.djmcc34.minesweeper

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.minesweeper.Game.State

private val BACKGROUND = Color.parseColor("#101820")
private val COVERED = Color.parseColor("#48647C")
private val OPEN = Color.parseColor("#F4F1EA")
private val EXPLODED = Color.parseColor("#FF3B30")
private val FLAG = Color.parseColor("#FF8A65")
private val HIGHLIGHT = Color.parseColor("#FFD600")
private val NUMBERS = listOf(
    "#0033DD", "#007A1F", "#D50000", "#4A0E8F", "#8B3A00", "#00707A", "#000000", "#555555",
).map(Color::parseColor)

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class GameView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("minesweeper", Context.MODE_PRIVATE)

    // Keyed by board setup, so changing the constants never mixes saves or best times.
    private val gameKey = "game_${ROWS}x${COLS}_$MINES"
    private val bestKey = "best_${ROWS}x${COLS}_$MINES"

    private var game = prefs.getString(gameKey, null)?.let { Game.load(it) } ?: Game()
    private var bestMs = prefs.getLong(bestKey, Long.MAX_VALUE)
    private var newBest = false

    private var onScreen = false
    private var lastSync = 0L
    private val tick = Runnable { refresh() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val flagPath = Path()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    fun resume() {
        onScreen = true
        lastSync = SystemClock.elapsedRealtime()
        refresh()
    }

    fun pause() {
        syncTime()
        onScreen = false
        removeCallbacks(tick)
        save()
    }

    private fun save() {
        prefs.edit().putString(gameKey, game.save()).putLong(bestKey, bestMs).apply()
    }

    private fun syncTime() {
        val now = SystemClock.elapsedRealtime()
        if (onScreen) game.addTime(now - lastSync)
        lastSync = now
    }

    private fun refresh() {
        syncTime()
        invalidate()
        removeCallbacks(tick)
        if (onScreen && game.state == State.PLAYING) postDelayed(tick, 1000 - game.elapsedMs % 1000)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // Only movement repeats while a key is held.
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> game.move(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN -> game.move(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT -> game.move(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> game.move(0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (first) reveal()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            KeyEvent.KEYCODE_1 -> if (first) game.toggleFlag()
            KeyEvent.KEYCODE_0 -> if (first) requestNewGame()
            else -> return super.onKeyDown(keyCode, event)
        }
        refresh()
        return true
    }

    private fun reveal() {
        syncTime()
        val before = game.state
        game.reveal()
        if (game.state == before) return
        if (game.state == State.WON && game.elapsedMs < bestMs) {
            bestMs = game.elapsedMs
            newBest = true
        }
        save()
    }

    private fun showMenu() {
        val items = arrayOf(context.getString(R.string.new_game), context.getString(R.string.help_title))
        AlertDialog.Builder(context).setItems(items) { _, item ->
            if (item == 0) requestNewGame() else showHelp()
        }.show().listView.requestFocus()
    }

    private fun showHelp() {
        AlertDialog.Builder(context)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    private fun requestNewGame() {
        if (game.state != State.PLAYING) return newGame()
        AlertDialog.Builder(context)
            .setMessage(R.string.confirm_new)
            .setPositiveButton(R.string.yes) { _, _ -> newGame() }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun newGame() {
        game = Game()
        newBest = false
        refresh()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val cell = (width / COLS).toFloat()
        val left = (width - cell * COLS) / 2
        val top = height - cell * ROWS
        drawHud(canvas, top)
        for (i in 0 until ROWS * COLS) {
            drawCell(canvas, i, left + i % COLS * cell, top + i / COLS * cell, cell)
        }
        drawHighlight(canvas, left, top, cell)
    }

    private fun drawHud(canvas: Canvas, hudHeight: Float) {
        val pad = width * 0.03f
        val big = hudHeight * 0.42f
        val iconY = hudHeight * 0.3f

        drawMine(canvas, pad + big / 2, iconY, big, Color.WHITE)
        text.color = Color.WHITE
        text.textSize = big
        text.textAlign = Paint.Align.LEFT
        drawTextCentered(canvas, game.minesLeft.toString(), pad * 2 + big, iconY)
        text.textAlign = Paint.Align.RIGHT
        drawTextCentered(canvas, formatTime(game.elapsedMs), width - pad, iconY)

        val message = when (game.state) {
            State.NEW -> context.getString(R.string.help)
            State.PLAYING -> context.getString(
                R.string.best, if (bestMs == Long.MAX_VALUE) "--" else formatTime(bestMs),
            )
            State.WON -> context.getString(if (newBest) R.string.won_best else R.string.won)
            State.LOST -> context.getString(R.string.lost)
        }
        text.color = HIGHLIGHT
        text.textSize = hudHeight * 0.25f
        text.textAlign = Paint.Align.CENTER
        drawTextCentered(canvas, message, width / 2f, hudHeight * 0.76f)
    }

    private fun drawCell(canvas: Canvas, i: Int, x: Float, y: Float, cell: Float) {
        val lost = game.state == State.LOST
        val showMine = lost && game.isMine(i) && !game.isFlagged(i)
        val cx = x + cell / 2
        val cy = y + cell / 2

        fill.color = when {
            showMine && game.isRevealed(i) -> EXPLODED
            showMine || game.isRevealed(i) -> OPEN
            else -> COVERED
        }
        val gap = maxOf(1f, cell * 0.04f)
        canvas.drawRect(x, y, x + cell - gap, y + cell - gap, fill)

        if (showMine) {
            drawMine(canvas, cx, cy, cell * 0.8f, Color.BLACK)
        } else if (game.isFlagged(i)) {
            drawFlag(canvas, x, y, cell)
            if (lost && !game.isMine(i)) {
                line.color = Color.WHITE
                line.strokeWidth = cell * 0.12f
                val r = cell * 0.35f
                canvas.drawLine(cx - r, cy - r, cx + r, cy + r, line)
                canvas.drawLine(cx - r, cy + r, cx + r, cy - r, line)
            }
        } else if (game.isRevealed(i) && game.number(i) > 0) {
            val n = game.number(i)
            text.color = NUMBERS[n - 1]
            text.textSize = cell * 0.9f
            text.textAlign = Paint.Align.CENTER
            drawTextCentered(canvas, n.toString(), cx, cy)
        }
    }

    private fun drawFlag(canvas: Canvas, x: Float, y: Float, cell: Float) {
        fill.color = Color.WHITE
        canvas.drawRect(x + cell * 0.25f, y + cell * 0.15f, x + cell * 0.37f, y + cell * 0.85f, fill)
        flagPath.rewind()
        flagPath.moveTo(x + cell * 0.37f, y + cell * 0.15f)
        flagPath.lineTo(x + cell * 0.85f, y + cell * 0.36f)
        flagPath.lineTo(x + cell * 0.37f, y + cell * 0.58f)
        flagPath.close()
        fill.color = FLAG
        canvas.drawPath(flagPath, fill)
    }

    private fun drawMine(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        fill.color = color
        canvas.drawCircle(cx, cy, size * 0.32f, fill)
        line.color = color
        line.strokeWidth = size * 0.12f
        val r = size / 2
        val d = r * 0.7f
        canvas.drawLine(cx - r, cy, cx + r, cy, line)
        canvas.drawLine(cx, cy - r, cx, cy + r, line)
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, line)
        canvas.drawLine(cx - d, cy + d, cx + d, cy - d, line)
    }

    /** Yellow ring edged in black, so it stands out on both dark and light cells. */
    private fun drawHighlight(canvas: Canvas, left: Float, top: Float, cell: Float) {
        val ring = cell * 0.15f
        val edge = cell * 0.28f
        val inset = edge / 2
        val x = left + game.cursor % COLS * cell
        val y = top + game.cursor / COLS * cell
        // Sits just outside the cell to keep the number clear, but never past the board's edge.
        val l = maxOf(x - ring, left) + inset
        val t = maxOf(y - ring, top) + inset
        val r = minOf(x + cell + ring, left + cell * COLS) - inset
        val b = minOf(y + cell + ring, top + cell * ROWS) - inset
        line.color = Color.BLACK
        line.strokeWidth = edge
        canvas.drawRect(l, t, r, b, line)
        line.color = HIGHLIGHT
        line.strokeWidth = ring
        canvas.drawRect(l, t, r, b, line)
    }

    private fun drawTextCentered(canvas: Canvas, s: String, x: Float, centerY: Float) {
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, centerY + text.textSize * 0.36f, text)
    }

    private fun formatTime(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
}
