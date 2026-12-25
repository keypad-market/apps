package io.github.djmcc34.yacht

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.View

private val BACKGROUND = Color.parseColor("#101820")
private val OPEN = Color.parseColor("#2C3A47")
private val HIGHLIGHT = Color.parseColor("#FFD600")
private val DIM = Color.parseColor("#A9B6C2")
private const val SAVE_KEY = "game"
private const val HIGH_KEY = "high"
private const val HIGH_SCORES = 10
private const val COLUMN = 6
private val NAMES = listOf(
    R.string.ones, R.string.twos, R.string.threes, R.string.fours, R.string.fives, R.string.sixes,
    R.string.full_house, R.string.four_of_a_kind, R.string.little_straight, R.string.big_straight,
    R.string.choice, R.string.yacht,
)

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class MainView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("yacht", Context.MODE_PRIVATE)
    private var game = prefs.getString(SAVE_KEY, null)?.let { Game.load(it) } ?: Game(1)

    /** The focused category's index, or null when the center key rolls. */
    private var focus: Int? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        focusNext()
    }

    /** Once nothing can be rolled, the center key has to score. */
    private fun focusNext() {
        val card = game.scores[game.player]
        focus = if (game.rolls == ROLLS) card.indexOfFirst { it == null } else null
    }

    private fun changed() {
        prefs.edit().putString(SAVE_KEY, game.save()).apply()
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> moveFocus(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveFocus(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> moveFocus(0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) press()
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_5 -> if (first && game.toggle(keyCode - KeyEvent.KEYCODE_1)) changed()
            KeyEvent.KEYCODE_STAR -> if (first && game.undo()) {
                focusNext()
                changed()
            }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** Up from the top row goes to the dice, down from the dice to the scorecard. */
    private fun moveFocus(dRow: Int, dCol: Int) {
        if (game.rolls == 0) return
        val at = focus
        focus = when {
            at == null -> if (dRow == 1) 0 else null
            dCol != 0 -> (at + COLUMN) % NAMES.size
            dRow == -1 && at % COLUMN == 0 -> if (game.rolls < ROLLS) null else at + COLUMN - 1
            dRow == 1 && at % COLUMN == COLUMN - 1 -> at - COLUMN + 1
            else -> at + dRow
        }
        invalidate()
    }

    private fun press() {
        val at = focus
        if (game.over) return newGame(game.players)
        val done = if (at == null) game.roll() else game.score(Category.entries[at])
        if (!done) return
        if (at != null || game.rolls == ROLLS) focusNext()
        changed()
    }

    /** A finished game counts from its last score, but is only written once it can't be undone any more. */
    private fun highScores(): List<Int> {
        val old = prefs.getString(HIGH_KEY, null).orEmpty().split(",").mapNotNull { it.toIntOrNull() }
        val new = if (game.over) List(game.players) { game.total(it) } else emptyList()
        return (old + new).sortedDescending().take(HIGH_SCORES)
    }

    private fun newGame(players: Int) {
        prefs.edit().putString(HIGH_KEY, highScores().joinToString(",")).apply()
        game = Game(players)
        focusNext()
        changed()
    }

    private fun showMenu() {
        val items = arrayOf(R.string.new_game, R.string.help, R.string.high_scores).map { context.getString(it) }
        AlertDialog.Builder(context).setItems(items.toTypedArray()) { _, item ->
            when (item) {
                0 -> choosePlayers()
                1 -> showText(null, context.getString(R.string.help_text))
                2 -> showText(
                    context.getString(R.string.high_scores),
                    highScores().withIndex().joinToString("\n") { "${it.index + 1}.  ${it.value}" }
                        .ifEmpty { context.getString(R.string.no_scores) },
                )
            }
        }.show()
    }

    private fun choosePlayers() {
        val names = (1..MAX_PLAYERS).map { resources.getQuantityString(R.plurals.players, it, it) }.toTypedArray()
        AlertDialog.Builder(context).setSingleChoiceItems(names, game.players - 1) { dialog, item ->
            dialog.dismiss()
            confirmLoss { newGame(item + 1) }
        }.show()
    }

    private fun showText(title: String?, message: String) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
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
        val header = height * 0.08f
        val diceTop = header
        val die = width * 0.165f
        val cardTop = diceTop + die * 1.42f
        val footer = height * 0.08f
        drawHeader(canvas, header)
        for (i in 0 until DICE) drawDie(canvas, i, width * (i + 0.5f) / DICE - die / 2, diceTop, die)
        val row = (height - footer - cardTop) / COLUMN
        for (i in NAMES.indices) drawCategory(canvas, i, i / COLUMN * width / 2f, cardTop + i % COLUMN * row, row)
        drawFooter(canvas, height - footer / 2, footer)
    }

    /** Everybody's total. The player whose turn it is has a filled background. */
    private fun drawHeader(canvas: Canvas, size: Float) {
        val slot = width.toFloat() / game.players
        val best = List(game.players) { game.total(it) }.max()
        for (p in 0 until game.players) {
            val marked = if (game.over) game.total(p) == best else p == game.player
            if (marked && game.players > 1) {
                fill.color = HIGHLIGHT
                canvas.drawRect(p * slot, 0f, (p + 1) * slot, size * 0.92f, fill)
            }
            text.color = if (marked && game.players > 1) Color.BLACK else Color.WHITE
            text.textSize = size * 0.72f
            val label = if (game.players == 1) context.getString(R.string.total, game.total(p))
            else context.getString(R.string.player_total, p + 1, game.total(p))
            drawText(canvas, label, (p + 0.5f) * slot, size * 0.46f, Paint.Align.CENTER, slot * 0.96f)
        }
    }

    /** Held dice are inverted and say so. */
    private fun drawDie(canvas: Canvas, i: Int, x: Float, y: Float, size: Float) {
        val held = game.held[i]
        val blank = game.rolls == 0
        val r = size * 0.15f
        line.color = if (held) HIGHLIGHT else DIM
        line.strokeWidth = size * 0.07f
        fill.color = if (held) Color.BLACK else Color.WHITE
        if (!blank) canvas.drawRoundRect(x, y, x + size, y + size, r, r, fill)
        if (blank || held) canvas.drawRoundRect(x + 1, y + 1, x + size - 1, y + size - 1, r, r, line)
        if (!blank) {
            fill.color = if (held) HIGHLIGHT else Color.BLACK
            val value = game.dice[i]
            for (row in 0..2) for (col in 0..2) {
                val on = when {
                    row == 1 && col == 1 -> value % 2 == 1
                    row == col -> value >= 2
                    row + col == 2 -> value >= 4
                    row == 1 -> value == 6
                    else -> false
                }
                if (on) canvas.drawCircle(x + size * (0.24f + col * 0.26f), y + size * (0.24f + row * 0.26f), size * 0.1f, fill)
            }
        }
        text.color = if (held) HIGHLIGHT else Color.WHITE
        text.textSize = size * 0.36f
        val label = if (held) context.getString(R.string.held, i + 1) else "${i + 1}"
        drawText(canvas, label, x + size / 2, y + size * 1.2f, Paint.Align.CENTER, size * 1.15f)
    }

    /** Open categories are boxed and show possible points with a plus; scored ones are plain. */
    private fun drawCategory(canvas: Canvas, i: Int, x: Float, y: Float, row: Float) {
        val focused = i == focus
        val scored = game.scores[game.player][i]
        val gap = maxOf(1f, width / 160f)
        val w = width / 2f
        if (focused || scored == null) {
            fill.color = if (focused) HIGHLIGHT else OPEN
            canvas.drawRect(x + gap, y + gap, x + w - gap, y + row - gap, fill)
        }
        val value = scored?.toString() ?: game.preview(Category.entries[i])?.let { "+$it" }.orEmpty()
        text.color = if (focused) Color.BLACK else if (scored != null) DIM else Color.WHITE
        text.textSize = row * 0.56f
        val pad = gap * 4
        drawText(canvas, value, x + w - pad, y + row / 2, Paint.Align.RIGHT, w)
        val room = w - pad * 3.5f - text.measureText(value)
        text.textSize = row * 0.5f
        drawText(canvas, context.getString(NAMES[i]), x + pad, y + row / 2, Paint.Align.LEFT, room)
    }

    private fun drawFooter(canvas: Canvas, y: Float, size: Float) {
        val at = focus
        val action = when {
            game.over -> context.getString(R.string.over)
            at == null && game.canRoll -> context.getString(R.string.roll, ROLLS - game.rolls)
            at == null -> context.getString(R.string.all_held)
            else -> game.preview(Category.entries[at])?.let { context.getString(R.string.score, it) }
                ?: context.getString(R.string.taken)
        }
        val pad = width * 0.03f
        text.textSize = size * 0.68f
        text.color = HIGHLIGHT
        drawText(canvas, action, width / 2f, y, Paint.Align.CENTER, width * 0.5f)
        text.textSize = size * 0.68f
        text.color = Color.WHITE
        drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT, width * 0.25f)
        if (game.canUndo) drawText(canvas, context.getString(R.string.undo), width - pad, y, Paint.Align.RIGHT, width * 0.25f)
    }

    /** Shrinks the text if it is wider than [room]. */
    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align, room: Float) {
        text.textAlign = align
        text.textSize *= minOf(1f, room / maxOf(1f, text.measureText(s)))
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
