package io.github.djmcc34.a2048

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
private val EMPTY = Color.parseColor("#2C3A47")
private val HIGHLIGHT = Color.parseColor("#FFD600")
private val LABEL = Color.parseColor("#B8C4CE")

/** 2, 4, 8 ... 2048, then one color for everything above. */
private val TILES = listOf(
    "#EEE4DA", "#F2D48A", "#F2B179", "#F58549", "#C2410C", "#B91C1C",
    "#F5D000", "#8CC63F", "#1B7A34", "#1565C0", "#6A1B9A", "#FFFFFF",
).map(Color::parseColor)

private const val SLIDE_MS = 90f
private const val POP_MS = 90f
private const val SAVE_KEY = "game"

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class GameView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("2048", Context.MODE_PRIVATE)
    // The best score is also kept on its own, so a damaged save doesn't lose it.
    private var game = prefs.getString(SAVE_KEY, null)?.let { Game.load(it) } ?: Game(prefs.getInt("best", 0))

    /** Only drawing looks at this; the game itself has already moved on, so keys never wait. */
    private var movedAt = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        // Condensed fits 5 digits in a tile at a readable size.
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private fun save() = prefs.edit().putString(SAVE_KEY, game.save()).putInt("best", game.best).apply()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val action: () -> Unit = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> ({ move(Direction.UP) })
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> ({ move(Direction.LEFT) })
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> ({ move(Direction.RIGHT) })
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> ({ move(Direction.DOWN) })
            KeyEvent.KEYCODE_STAR -> ::undo
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> ::answerMessage
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> ::showMenu
            else -> return super.onKeyDown(keyCode, event)
        }
        if (event.repeatCount == 0) action()
        return true
    }

    private fun move(direction: Direction) {
        if (!game.move(direction)) return
        movedAt = SystemClock.uptimeMillis()
        save()
        invalidate()
    }

    private fun undo() {
        if (game.undo()) showStill()
    }

    private fun answerMessage() {
        if (game.won) {
            game.keepGoing()
            showStill()
        } else if (game.over) {
            newGame()
        }
    }

    private fun newGame() {
        game = Game(game.best)
        showStill()
    }

    /** Saves and draws the board without replaying the last move. */
    private fun showStill() {
        movedAt = 0
        save()
        invalidate()
    }

    private fun showMenu() {
        val items = arrayOf(context.getString(R.string.new_game), context.getString(R.string.help))
        AlertDialog.Builder(context).setItems(items) { _, item ->
            if (item == 0) requestNewGame() else showHelp()
        }.show()
    }

    private fun showHelp() {
        AlertDialog.Builder(context)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    private fun requestNewGame() {
        if (!game.inProgress) return newGame()
        AlertDialog.Builder(context)
            .setMessage(R.string.confirm_new)
            .setPositiveButton(R.string.yes) { _, _ -> newGame() }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val gap = width / 60f
        val cell = (width - gap * (SIZE + 1)) / SIZE
        val top = (height - width) * 0.64f
        fun x(i: Float) = gap + i * (cell + gap)
        fun y(i: Float) = top + gap + i * (cell + gap)

        drawHeader(canvas, top)
        fill.color = EMPTY
        for (i in game.board.indices) {
            drawBox(canvas, x((i % SIZE).toFloat()), y((i / SIZE).toFloat()), cell)
        }

        val elapsed = SystemClock.uptimeMillis() - movedAt
        val slide = elapsed / SLIDE_MS
        val pop = (elapsed - SLIDE_MS) / POP_MS
        if (slide < 1) {
            for (s in game.slides) {
                val col = s.from % SIZE + (s.to % SIZE - s.from % SIZE) * slide
                val row = s.from / SIZE + (s.to / SIZE - s.from / SIZE) * slide
                drawTile(canvas, s.value, x(col), y(row), cell, 1f)
            }
        } else {
            for ((i, value) in game.board.withIndex()) {
                if (value == 0) continue
                val scale = when {
                    pop >= 1 -> 1f
                    i == game.spawned -> pop
                    // A merged tile swells into the gaps, then settles.
                    game.slides.count { it.to == i } > 1 -> 1f + 0.14f * (1 - pop)
                    else -> 1f
                }
                drawTile(canvas, value, x((i % SIZE).toFloat()), y((i / SIZE).toFloat()), cell, scale)
            }
        }
        if (pop < 1) postInvalidateOnAnimation() else drawMessage(canvas, top)
        drawFooter(canvas, top + width)
    }

    private fun drawBox(canvas: Canvas, x: Float, y: Float, size: Float) {
        val r = size * 0.08f
        canvas.drawRoundRect(x, y, x + size, y + size, r, r, fill)
    }

    private fun drawTile(canvas: Canvas, value: Int, x: Float, y: Float, cell: Float, scale: Float) {
        val size = cell * scale
        val color = TILES[minOf(Integer.numberOfTrailingZeros(value), TILES.size) - 1]
        fill.color = color
        drawBox(canvas, x + (cell - size) / 2, y + (cell - size) / 2, size)
        text.color = if (Color.luminance(color) > 0.25f) Color.BLACK else Color.WHITE
        val label = value.toString()
        text.textSize = size * 0.62f
        // Shrink long numbers until they fit.
        text.textSize *= minOf(1f, size * 0.9f / text.measureText(label))
        drawCentered(canvas, label, x + cell / 2, y + cell / 2)
    }

    private fun drawHeader(canvas: Canvas, height: Float) {
        drawCounter(canvas, R.string.score, game.score, width * 0.25f, height)
        drawCounter(canvas, R.string.best, game.best, width * 0.75f, height)
    }

    private fun drawCounter(canvas: Canvas, label: Int, value: Int, x: Float, height: Float) {
        text.color = LABEL
        text.textSize = height * 0.28f
        drawCentered(canvas, context.getString(label), x, height * 0.24f)
        text.color = Color.WHITE
        text.textSize = height * 0.5f
        drawCentered(canvas, value.toString(), x, height * 0.67f)
    }

    private fun drawFooter(canvas: Canvas, top: Float) {
        val pad = width * 0.03f
        val y = (top + height) / 2
        text.color = Color.WHITE
        text.textSize = (height - top) * 0.64f
        text.textAlign = Paint.Align.LEFT
        drawCentered(canvas, context.getString(R.string.menu), pad, y)
        text.textAlign = Paint.Align.RIGHT
        drawCentered(canvas, context.getString(R.string.undo), width - pad, y)
        text.textAlign = Paint.Align.CENTER
    }

    /** A band across the middle, drawn from the game's state so it survives being killed. */
    private fun drawMessage(canvas: Canvas, top: Float) {
        val (title, keys) = when {
            game.won -> R.string.won to R.string.won_keys
            game.over -> R.string.over to R.string.over_keys
            else -> return
        }
        val middle = top + width / 2f
        val half = width * 0.15f
        fill.color = Color.BLACK
        canvas.drawRect(0f, middle - half, width.toFloat(), middle + half, fill)
        text.color = HIGHLIGHT
        text.textSize = half * 0.8f
        drawCentered(canvas, context.getString(title), width / 2f, middle - half * 0.42f)
        text.color = Color.WHITE
        text.textSize = half * 0.6f
        drawCentered(canvas, context.getString(keys), width / 2f, middle + half * 0.48f)
    }

    private fun drawCentered(canvas: Canvas, s: String, x: Float, y: Float) {
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
