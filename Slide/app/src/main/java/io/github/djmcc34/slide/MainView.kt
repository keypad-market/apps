package io.github.djmcc34.slide

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View

private val BACKGROUND = Color.parseColor("#101820")
private val BOARD = Color.parseColor("#2C3A47")
private val LOOSE = Color.parseColor("#EEE4DA")
private val PLACED = Color.parseColor("#1B7A34")
private val HIGHLIGHT = Color.parseColor("#FFD600")
private val LABEL = Color.parseColor("#B8C4CE")
private const val SAVE_KEY = "game"

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class MainView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("slide", Context.MODE_PRIVATE)
    private var game = prefs.getString(SAVE_KEY, null)?.let { Game.load(it) } ?: Game.new(4)

    private var onScreen = false
    private var lastSync = 0L
    private val tick = Runnable { refresh() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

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

    // A menu or question takes the focus: the clock waits for the board to come back.
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) resume() else pause()
    }

    private fun save() = prefs.edit().putString(SAVE_KEY, game.save()).apply()

    private fun syncTime() {
        val now = SystemClock.elapsedRealtime()
        if (onScreen) game.addTime(now - lastSync)
        lastSync = now
    }

    private fun refresh() {
        syncTime()
        invalidate()
        removeCallbacks(tick)
        if (onScreen && game.inProgress) postDelayed(tick, 1000 - game.elapsedMs % 1000)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> move(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> move(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> move(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> move(0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first && game.solved) newGame(game.size)
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun move(dRow: Int, dCol: Int) {
        // Before the move, as the winning one stops the clock.
        syncTime()
        if (!game.move(dRow, dCol)) return
        if (game.solved) {
            val size = game.size
            prefs.edit()
                .putInt("moves$size", minOf(game.moves, prefs.getInt("moves$size", Int.MAX_VALUE)))
                .putLong("time$size", minOf(game.elapsedMs, prefs.getLong("time$size", Long.MAX_VALUE)))
                .apply()
        }
        save()
        refresh()
    }

    private fun newGame(size: Int) {
        game = Game.new(size)
        save()
        refresh()
    }

    private fun showMenu() {
        val items = arrayOf(
            context.getString(R.string.new_game),
            context.getString(R.string.size, game.size),
            context.getString(R.string.help),
        )
        AlertDialog.Builder(context).setItems(items) { _, item ->
            when (item) {
                0 -> confirmLoss { newGame(game.size) }
                1 -> chooseSize()
                2 -> showHelp()
            }
        }.show()
    }

    /** Picking a size starts a new game at it. */
    private fun chooseSize() {
        val names = Game.SIZES.map { "$it × $it" }.toTypedArray()
        AlertDialog.Builder(context)
            .setSingleChoiceItems(names, game.size - Game.SIZES.first) { dialog, item ->
                dialog.dismiss()
                confirmLoss { newGame(Game.SIZES.first + item) }
            }.show()
    }

    private fun showHelp() {
        AlertDialog.Builder(context)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    private fun confirmLoss(action: () -> Unit) {
        if (!game.inProgress) return action()
        AlertDialog.Builder(context)
            .setMessage(R.string.confirm_lose)
            .setPositiveButton(R.string.yes) { _, _ -> action() }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val top = (height - width) * 0.66f
        drawHeader(canvas, top)

        fill.color = BOARD
        canvas.drawRect(0f, top, width.toFloat(), top + width, fill)
        val gap = width / 80f
        val cell = (width - gap * (game.size + 1)) / game.size
        for ((i, tile) in game.tiles.withIndex()) {
            if (tile == 0) continue
            val x = gap + i % game.size * (cell + gap)
            val y = top + gap + i / game.size * (cell + gap)
            drawTile(canvas, tile, game.inPlace(i), x, y, cell)
        }
        if (game.solved) drawSolved(canvas, top)

        text.color = Color.WHITE
        text.textSize = (height - top - width) * 0.64f
        drawText(canvas, context.getString(R.string.menu), width * 0.03f, (top + width + height) / 2, Paint.Align.LEFT)
        drawText(canvas, "${game.size} × ${game.size}", width * 0.97f, (top + width + height) / 2, Paint.Align.RIGHT)
    }

    /** Tiles in place are dark with a bar under the number, so color is not the only sign. */
    private fun drawTile(canvas: Canvas, tile: Int, placed: Boolean, x: Float, y: Float, cell: Float) {
        fill.color = if (placed) PLACED else LOOSE
        val r = cell * 0.08f
        canvas.drawRoundRect(x, y, x + cell, y + cell, r, r, fill)
        text.color = if (placed) Color.WHITE else Color.BLACK
        text.textSize = cell * 0.6f
        drawText(canvas, "$tile", x + cell / 2, y + cell * 0.46f, Paint.Align.CENTER)
        if (placed) {
            fill.color = Color.WHITE
            canvas.drawRect(x + cell * 0.2f, y + cell * 0.8f, x + cell * 0.8f, y + cell * 0.88f, fill)
        }
    }

    private fun drawHeader(canvas: Canvas, height: Float) {
        val size = game.size
        val bestMoves = if (prefs.contains("moves$size")) prefs.getInt("moves$size", 0).toString() else "–"
        val bestTime = if (prefs.contains("time$size")) formatTime(prefs.getLong("time$size", 0)) else "–"
        drawCounter(canvas, R.string.moves, game.moves.toString(), bestMoves, width * 0.25f, height)
        drawCounter(canvas, R.string.time, formatTime(game.elapsedMs), bestTime, width * 0.75f, height)
    }

    private fun drawCounter(canvas: Canvas, label: Int, value: String, best: String, x: Float, height: Float) {
        text.color = Color.WHITE
        text.textSize = height * 0.42f
        drawText(canvas, context.getString(label, value), x, height * 0.3f, Paint.Align.CENTER)
        text.color = LABEL
        text.textSize = height * 0.32f
        drawText(canvas, context.getString(R.string.best, best), x, height * 0.74f, Paint.Align.CENTER)
    }

    private fun drawSolved(canvas: Canvas, top: Float) {
        val middle = top + width / 2f
        val half = width * 0.15f
        fill.color = Color.BLACK
        canvas.drawRect(0f, middle - half, width.toFloat(), middle + half, fill)
        text.color = HIGHLIGHT
        text.textSize = half * 0.8f
        drawText(canvas, context.getString(R.string.solved), width / 2f, middle - half * 0.42f, Paint.Align.CENTER)
        text.color = Color.WHITE
        text.textSize = half * 0.6f
        drawText(canvas, context.getString(R.string.solved_keys), width / 2f, middle + half * 0.48f, Paint.Align.CENTER)
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }

    private fun formatTime(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
}
