package io.github.djmcc34.sudoku

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import kotlin.concurrent.thread

private val BACKGROUND = Color.parseColor("#101820")
private val THIN_LINE = Color.parseColor("#7A838C")
private val GIVEN_CELL = Color.parseColor("#CDD5DC")
private val ENTRY = Color.parseColor("#0033DD")
private val MISTAKE = Color.parseColor("#D50000")
private val HIGHLIGHT = Color.parseColor("#FFD600")
private const val SAVE_KEY = "game"
private val LEVEL_NAMES = listOf(R.string.easy, R.string.medium, R.string.hard)

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class GameView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("sudoku", Context.MODE_PRIVATE)

    /** Null only until the first ever puzzle is made. */
    private var game = prefs.getString(SAVE_KEY, null)?.let { Game.load(it) }
    private var generating = false
    private var highlighted = 0
    private var message: String? = null

    private var onScreen = false
    private var lastSync = 0L
    private val tick = Runnable { refresh() }

    private val fill = Paint()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        if (game == null) newGame(Level.EASY)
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
        game?.let { prefs.edit().putString(SAVE_KEY, it.save()).apply() }
    }

    private fun syncTime() {
        val now = SystemClock.elapsedRealtime()
        if (onScreen && !generating) game?.addTime(now - lastSync)
        lastSync = now
    }

    private fun refresh() {
        syncTime()
        invalidate()
        removeCallbacks(tick)
        val game = game ?: return
        if (onScreen && !generating && !game.solved) postDelayed(tick, 1000 - game.elapsedMs % 1000)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val game = game
        if (game == null || generating) return super.onKeyDown(keyCode, event)
        // Only movement repeats while a key is held.
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> game.move(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN -> game.move(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT -> game.move(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> game.move(0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (game.solved) return true.also { newGame(game.puzzle.level) }
                val digit = game.values[game.cursor]
                highlighted = if (digit == highlighted) 0 else digit
            }
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 ->
                if (first) edit { game.enter(keyCode - KeyEvent.KEYCODE_0) }
            KeyEvent.KEYCODE_0 -> if (first) edit { game.erase() }
            KeyEvent.KEYCODE_POUND -> if (first) edit { game.undo() }
            KeyEvent.KEYCODE_STAR -> if (first) edit { game.pencil = !game.pencil }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU ->
                if (first) showMenu(game)
            else -> return super.onKeyDown(keyCode, event)
        }
        refresh()
        return true
    }

    private fun edit(change: () -> Unit) {
        syncTime()
        message = null
        change()
        save()
    }

    private fun showMenu(game: Game) {
        val level = context.getString(LEVEL_NAMES[game.puzzle.level.ordinal])
        val items = arrayOf(
            context.getString(R.string.new_game),
            context.getString(R.string.difficulty, level),
            context.getString(R.string.check),
            context.getString(R.string.restart),
            context.getString(R.string.help),
        )
        AlertDialog.Builder(context).setItems(items) { _, item ->
            when (item) {
                0 -> confirmLoss(game) { newGame(game.puzzle.level) }
                1 -> chooseLevel(game)
                2 -> check(game)
                3 -> confirmLoss(game) { start(Game(game.puzzle)) }
                4 -> showHelp()
            }
        }.show()
    }

    private fun showHelp() {
        AlertDialog.Builder(context)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    /** Picking a level starts a new game at it. */
    private fun chooseLevel(game: Game) {
        val names = LEVEL_NAMES.map { context.getString(it) }.toTypedArray()
        AlertDialog.Builder(context)
            .setSingleChoiceItems(names, game.puzzle.level.ordinal) { dialog, item ->
                dialog.dismiss()
                confirmLoss(game) { newGame(Level.entries[item]) }
            }.show()
    }

    private fun check(game: Game) {
        val mistakes = game.check()
        message = if (mistakes == 0) context.getString(R.string.no_mistakes)
        else resources.getQuantityString(R.plurals.mistakes, mistakes, mistakes)
        save()
        refresh()
    }

    private fun confirmLoss(game: Game, action: () -> Unit) {
        if (!game.hasProgress) return action()
        AlertDialog.Builder(context)
            .setMessage(R.string.confirm_lose)
            .setPositiveButton(R.string.yes) { _, _ -> action() }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    /** The current game stays saved until the new one is ready. */
    private fun newGame(level: Level) {
        syncTime()
        generating = true
        refresh()
        thread {
            val puzzle = generate(level)
            // Never runs if the activity was destroyed meanwhile, so it can't overwrite a newer game.
            post { start(Game(puzzle)) }
        }
    }

    private fun start(newGame: Game) {
        syncTime()
        generating = false
        game = newGame
        highlighted = 0
        message = null
        save()
        refresh()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val thin = maxOf(1, width / 240)
        val thick = thin * 3
        // Outer edges and lines inside boxes are thin; the two lines between boxes are thick.
        val cell = (width - thin * 8 - thick * 2) / 9
        val board = cell * 9 + thin * 8 + thick * 2
        val left = (width - board) / 2
        val top = (height - board) * 3 / 8
        fun offset(k: Int) = thin + k * (cell + thin) + k / 3 * (thick - thin)

        fill.color = Color.BLACK
        drawSquare(canvas, left, top, board)
        fill.color = THIN_LINE
        for (b in 0 until 9) {
            drawSquare(canvas, left + offset(b % 3 * 3), top + offset(b / 3 * 3), cell * 3 + thin * 2)
        }
        for (i in 0 until 81) {
            drawCell(canvas, i, left + offset(i % 9), top + offset(i / 9), cell)
        }
        game?.let {
            val x = left + offset(it.cursor % 9)
            val y = top + offset(it.cursor / 9)
            drawCursor(canvas, x, y, cell, thin)
            // Again on top, so the ring never clips pencil marks.
            drawCell(canvas, it.cursor, x, y, cell)
        }
        drawHud(canvas, top.toFloat(), (top + board).toFloat())
    }

    private fun drawSquare(canvas: Canvas, x: Int, y: Int, size: Int) =
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + size).toFloat(), (y + size).toFloat(), fill)

    /**
     * Givens are bold on a shaded cell, entries light on white, mistakes struck through, and
     * highlighted numbers inverted, so none of them relies on color.
     */
    private fun drawCell(canvas: Canvas, i: Int, x: Int, y: Int, cell: Int) {
        val given = game?.isGiven(i) == true
        fill.color = if (given) GIVEN_CELL else Color.WHITE
        drawSquare(canvas, x, y, cell)
        val game = game ?: return
        val digit = game.values[i]
        if (digit == 0) return drawNotes(canvas, game.notes[i], x, y, cell)

        val cx = x + cell / 2f
        val cy = y + cell / 2f
        val inverted = digit == highlighted
        if (inverted) {
            fill.color = Color.BLACK
            drawSquare(canvas, x, y, cell)
        }
        text.color = when {
            inverted -> Color.WHITE
            game.wrong[i] -> MISTAKE
            given -> Color.BLACK
            else -> ENTRY
        }
        text.typeface = if (given) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.textSize = cell * 0.88f
        text.textAlign = Paint.Align.CENTER
        drawTextCentered(canvas, digit.toString(), cx, cy)
        if (game.wrong[i]) {
            line.color = MISTAKE
            line.strokeWidth = cell * 0.1f
            val r = cell * 0.42f
            canvas.drawLine(cx - r, cy + r, cx + r, cy - r, line)
        }
    }

    private fun drawNotes(canvas: Canvas, notes: Int, x: Int, y: Int, cell: Int) {
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = cell * 0.4f
        text.textAlign = Paint.Align.CENTER
        val third = cell / 3f
        for (d in 0 until 9) {
            if (notes shr d and 1 == 0) continue
            val nx = x + d % 3 * third
            val ny = y + d / 3 * third
            val inverted = d + 1 == highlighted
            if (inverted) {
                fill.color = Color.BLACK
                canvas.drawRect(nx, ny, nx + third, ny + third, fill)
            }
            text.color = if (inverted) Color.WHITE else Color.BLACK
            drawTextCentered(canvas, (d + 1).toString(), nx + third / 2, ny + third / 2)
        }
    }

    /** Yellow ring edged in black, around the cell. */
    private fun drawCursor(canvas: Canvas, x: Int, y: Int, cell: Int, thin: Int) {
        val out = thin * 1.5f
        for ((color, strokeWidth) in listOf(Color.BLACK to thin * 5f, HIGHLIGHT to thin * 3f)) {
            line.color = color
            line.strokeWidth = strokeWidth
            canvas.drawRect(x - out, y - out, x + cell + out, y + cell + out, line)
        }
    }

    private fun drawHud(canvas: Canvas, top: Float, bottom: Float) {
        val pad = width * 0.03f
        val row = (height - bottom) / 2
        text.typeface = Typeface.DEFAULT_BOLD
        text.color = Color.WHITE
        text.textSize = minOf(top, row) * 0.68f
        val game = game
        if (game != null) {
            text.textAlign = Paint.Align.LEFT
            val level = context.getString(LEVEL_NAMES[game.puzzle.level.ordinal])
            drawTextCentered(canvas, level, pad, top / 2)
            text.textAlign = Paint.Align.RIGHT
            drawTextCentered(canvas, formatTime(game.elapsedMs), width - pad, top / 2)
        }

        val status = when {
            generating -> context.getString(R.string.generating)
            game == null -> null
            game.solved -> context.getString(R.string.solved)
            message != null -> message
            game.full -> context.getString(R.string.full_wrong)
            else -> null
        }
        if (status != null) {
            text.color = HIGHLIGHT
            text.textAlign = Paint.Align.CENTER
            drawTextCentered(canvas, status, width / 2f, bottom + row / 2)
        }
        if (game == null || generating) return

        val keysY = bottom + row * 1.5f
        text.color = Color.WHITE
        text.textAlign = Paint.Align.LEFT
        drawTextCentered(canvas, context.getString(R.string.menu), pad, keysY)
        text.textAlign = Paint.Align.RIGHT
        drawTextCentered(canvas, context.getString(R.string.undo), width - pad, keysY)
        text.textAlign = Paint.Align.CENTER
        val notes = context.getString(R.string.notes)
        if (game.pencil) {
            val half = text.measureText(notes) / 2 + pad
            fill.color = HIGHLIGHT
            canvas.drawRect(width / 2f - half, bottom + row, width / 2f + half, height.toFloat(), fill)
            text.color = Color.BLACK
        }
        drawTextCentered(canvas, notes, width / 2f, keysY)
    }

    private fun drawTextCentered(canvas: Canvas, s: String, x: Float, centerY: Float) {
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, centerY + text.textSize * 0.36f, text)
    }

    private fun formatTime(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
}
