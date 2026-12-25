package io.github.djmcc34.sokoban

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.View

private val BACKGROUND = Color.parseColor("#101820")
private val FLOOR = Color.parseColor("#D9CDB8")
private val WALL = Color.parseColor("#4A5A68")
private val WALL_EDGE = Color.parseColor("#8496A6")
private val BOX = Color.parseColor("#B8651B")
private val STORED = Color.parseColor("#1B7A34")
private val HIGHLIGHT = Color.parseColor("#FFD600")
private const val SAVE_KEY = "game"

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class MainView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("sokoban", Context.MODE_PRIVATE)
    private var game = prefs.getString(SAVE_KEY, null)?.let { Game.load(it) } ?: Game(0)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    /** Fewest moves for a level, or 0 if it was never solved. */
    private fun best(number: Int) = prefs.getInt("best$number", 0)

    private fun changed() {
        prefs.edit().putString(SAVE_KEY, game.save()).apply()
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> move(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> move(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> move(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> move(0, 1)
            KeyEvent.KEYCODE_STAR -> if (game.undo()) changed()
            KeyEvent.KEYCODE_POUND -> if (first && game.restart()) changed()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first && game.solved) next()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun move(dRow: Int, dCol: Int) {
        if (!game.move(dRow, dCol)) return
        val best = best(game.number)
        if (game.solved && (best == 0 || game.moves < best)) {
            prefs.edit().putInt("best${game.number}", game.moves).apply()
        }
        changed()
    }

    private fun next() {
        if (game.number == LEVELS.lastIndex) return chooseLevel()
        game = Game(game.number + 1)
        changed()
    }

    private fun showMenu() {
        val items = arrayOf(context.getString(R.string.levels), context.getString(R.string.help))
        AlertDialog.Builder(context).setItems(items) { _, item ->
            if (item == 0) chooseLevel() else showHelp()
        }.show()
    }

    private fun chooseLevel() {
        val names = LEVELS.indices.map {
            if (best(it) == 0) context.getString(R.string.level, it + 1)
            else context.getString(R.string.level_done, it + 1, best(it))
        }.toTypedArray()
        AlertDialog.Builder(context).setSingleChoiceItems(names, game.number) { dialog, item ->
            dialog.dismiss()
            if (item == game.number && !game.solved) return@setSingleChoiceItems
            if (game.moves == 0 || game.solved) open(item) else confirmLoss { open(item) }
        }.show()
    }

    private fun open(number: Int) {
        game = Game(number)
        changed()
    }

    private fun confirmLoss(action: () -> Unit) {
        AlertDialog.Builder(context)
            .setMessage(R.string.confirm_lose)
            .setPositiveButton(R.string.yes) { _, _ -> action() }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun showHelp() {
        AlertDialog.Builder(context)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val bar = height * 0.08f
        val level = game.level
        val cell = minOf(width / level.width, ((height - bar * 2) / level.height).toInt()).toFloat()
        val left = (width - cell * level.width) / 2
        val top = bar + (height - bar * 2 - cell * level.height) / 2
        for (i in 0 until level.width * level.height) {
            val x = left + i % level.width * cell
            val y = top + i / level.width * cell
            if (i in level.walls) drawWall(canvas, x, y, cell)
            if (i in level.floor) {
                fill.color = FLOOR
                canvas.drawRect(x, y, x + cell, y + cell, fill)
                if (i in level.goals) drawGoal(canvas, x, y, cell)
                if (i in game.boxes) drawBox(canvas, i in level.goals, x, y, cell)
                if (i == game.player) drawPlayer(canvas, i in level.goals, x, y, cell)
            }
        }
        if (game.solved) drawSolved(canvas)

        val pad = width * 0.03f
        text.color = Color.WHITE
        text.textSize = bar * 0.68f
        drawText(canvas, context.getString(R.string.level, game.number + 1), pad, bar / 2, Paint.Align.LEFT)
        val best = best(game.number)
        val moves = if (best == 0) context.getString(R.string.moves, game.moves)
        else context.getString(R.string.moves_best, game.moves, best)
        drawText(canvas, moves, width - pad, bar / 2, Paint.Align.RIGHT)
        val y = height - bar / 2
        drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
        drawText(canvas, context.getString(R.string.undo), width / 2f, y, Paint.Align.CENTER)
        drawText(canvas, context.getString(R.string.restart), width - pad, y, Paint.Align.RIGHT)
    }

    private fun drawWall(canvas: Canvas, x: Float, y: Float, cell: Float) {
        fill.color = WALL
        canvas.drawRect(x, y, x + cell, y + cell, fill)
        line.color = WALL_EDGE
        line.strokeWidth = maxOf(1f, cell * 0.05f)
        // Bricks.
        canvas.drawLine(x, y + cell / 2, x + cell, y + cell / 2, line)
        canvas.drawLine(x, y, x + cell, y, line)
        canvas.drawLine(x + cell * 0.3f, y, x + cell * 0.3f, y + cell / 2, line)
        canvas.drawLine(x + cell * 0.75f, y + cell / 2, x + cell * 0.75f, y + cell, line)
    }

    private fun drawGoal(canvas: Canvas, x: Float, y: Float, cell: Float) {
        line.color = Color.BLACK
        line.strokeWidth = cell * 0.09f
        canvas.drawCircle(x + cell / 2, y + cell / 2, cell * 0.28f, line)
        fill.color = Color.BLACK
        canvas.drawCircle(x + cell / 2, y + cell / 2, cell * 0.09f, fill)
    }

    /** A crossed crate, or a dark one with a check mark once it is on a goal. */
    private fun drawBox(canvas: Canvas, stored: Boolean, x: Float, y: Float, cell: Float) {
        val a = cell * 0.08f
        val b = cell - a
        fill.color = if (stored) STORED else BOX
        canvas.drawRect(x + a, y + a, x + b, y + b, fill)
        line.color = Color.BLACK
        line.strokeWidth = cell * 0.07f
        canvas.drawRect(x + a, y + a, x + b, y + b, line)
        if (stored) {
            line.color = Color.WHITE
            line.strokeWidth = cell * 0.13f
            canvas.drawLine(x + cell * 0.25f, y + cell * 0.52f, x + cell * 0.43f, y + cell * 0.7f, line)
            canvas.drawLine(x + cell * 0.4f, y + cell * 0.7f, x + cell * 0.76f, y + cell * 0.3f, line)
        } else {
            canvas.drawLine(x + a, y + a, x + b, y + b, line)
            canvas.drawLine(x + b, y + a, x + a, y + b, line)
        }
    }

    /** The dot shows that there is a goal underneath. */
    private fun drawPlayer(canvas: Canvas, onGoal: Boolean, x: Float, y: Float, cell: Float) {
        val c = x + cell / 2
        fill.color = Color.BLACK
        canvas.drawCircle(c, y + cell * 0.3f, cell * 0.24f, fill)
        canvas.drawRoundRect(x + cell * 0.16f, y + cell * 0.46f, x + cell * 0.84f, y + cell * 0.96f, cell * 0.2f, cell * 0.2f, fill)
        fill.color = HIGHLIGHT
        canvas.drawCircle(c, y + cell * 0.3f, cell * 0.16f, fill)
        canvas.drawRoundRect(x + cell * 0.25f, y + cell * 0.55f, x + cell * 0.75f, y + cell * 0.88f, cell * 0.14f, cell * 0.14f, fill)
        if (onGoal) {
            fill.color = Color.BLACK
            canvas.drawCircle(c, y + cell * 0.71f, cell * 0.1f, fill)
        }
    }

    private fun drawSolved(canvas: Canvas) {
        val middle = height / 2f
        val half = width * 0.15f
        fill.color = Color.BLACK
        canvas.drawRect(0f, middle - half, width.toFloat(), middle + half, fill)
        text.color = HIGHLIGHT
        text.textSize = half * 0.8f
        drawText(canvas, context.getString(R.string.solved), width / 2f, middle - half * 0.42f, Paint.Align.CENTER)
        text.color = Color.WHITE
        text.textSize = half * 0.6f
        val keys = if (game.number == LEVELS.lastIndex) R.string.solved_last else R.string.solved_keys
        drawText(canvas, context.getString(keys), width / 2f, middle + half * 0.48f, Paint.Align.CENTER)
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
