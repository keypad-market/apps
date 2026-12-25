package io.github.djmcc34.reversi

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.View
import kotlin.concurrent.thread

private val BACKGROUND = Color.parseColor("#101820")
private val FELT = Color.parseColor("#1B7A34")
private val GRID = Color.parseColor("#0B3D1A")
private val HIGHLIGHT = Color.parseColor("#FFD600")
private const val SAVE_KEY = "game"
private const val HINTS_KEY = "hints"
private val LEVEL_NAMES = listOf(R.string.easy, R.string.medium, R.string.hard)

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class MainView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("reversi", Context.MODE_PRIVATE)
    private var game = prefs.getString(SAVE_KEY, null)?.let { Game.load(it) } ?: Game()
    private var hints = prefs.getBoolean(HINTS_KEY, true)
    private var cursor = 19

    /** Changes with every move, so an answer to an older position is dropped. */
    private var turn = 0

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        think()
    }

    private fun changed() {
        prefs.edit().putString(SAVE_KEY, game.save()).apply()
        turn++
        think()
        invalidate()
    }

    private fun think() {
        if (!game.computerToMove) return
        val asked = turn
        val board = game.board
        val level = game.level
        thread {
            val move = Computer(level).choose(board)
            // Never runs if the activity was destroyed meanwhile; the reopened app asks again.
            // The short wait lets the player see their own move first.
            postDelayed({
                if (asked == turn && game.play(move)) changed()
            }, 300)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> move(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT -> move(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> move(0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (game.over) newGame() else if (!game.computerToMove && game.play(cursor)) changed()
            }
            KeyEvent.KEYCODE_STAR -> if (first && game.undo()) changed()
            KeyEvent.KEYCODE_POUND -> if (first) {
                hints = !hints
                prefs.edit().putBoolean(HINTS_KEY, hints).apply()
                invalidate()
            }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun move(dRow: Int, dCol: Int) {
        cursor = (cursor / 8 + dRow + 8) % 8 * 8 + (cursor % 8 + dCol + 8) % 8
        invalidate()
    }

    private fun newGame() {
        game = Game(game.level, game.twoPlayers)
        changed()
    }

    private fun showMenu() {
        val mode = context.getString(if (game.twoPlayers) R.string.two_players else R.string.one_player)
        val items = arrayOf(
            context.getString(R.string.new_game),
            context.getString(R.string.level, context.getString(LEVEL_NAMES[game.level.ordinal])),
            context.getString(R.string.mode, mode),
            context.getString(R.string.help),
        )
        AlertDialog.Builder(context).setItems(items) { _, item ->
            when (item) {
                0 -> confirmLoss { newGame() }
                1 -> choose(LEVEL_NAMES, game.level.ordinal) { game.level = Level.entries[it] }
                2 -> choose(listOf(R.string.one_player, R.string.two_players), if (game.twoPlayers) 1 else 0) {
                    game.twoPlayers = it == 1
                }
                3 -> showHelp()
            }
        }.show()
    }

    /** Both settings can change in the middle of a game. */
    private fun choose(names: List<Int>, current: Int, action: (Int) -> Unit) {
        AlertDialog.Builder(context)
            .setSingleChoiceItems(names.map { context.getString(it) }.toTypedArray(), current) { dialog, item ->
                dialog.dismiss()
                action(item)
                changed()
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
        val cell = width / 8f
        val top = (height - width) * 0.66f
        drawHeader(canvas, top)

        fill.color = FELT
        canvas.drawRect(0f, top, width.toFloat(), top + width, fill)
        line.color = GRID
        line.strokeWidth = maxOf(1f, width / 240f)
        for (i in 0..8) {
            canvas.drawLine(i * cell, top, i * cell, top + width, line)
            canvas.drawLine(0f, top + i * cell, width.toFloat(), top + i * cell, line)
        }
        val legal = if (hints && !game.computerToMove) game.board.moves() else 0L
        for (i in 0 until 64) {
            val x = (i % 8 + 0.5f) * cell
            val y = top + (i / 8 + 0.5f) * cell
            when {
                game.black ushr i and 1L != 0L -> drawDisc(canvas, true, x, y, cell * 0.42f)
                game.white ushr i and 1L != 0L -> drawDisc(canvas, false, x, y, cell * 0.42f)
                legal ushr i and 1L != 0L -> {
                    fill.color = Color.WHITE
                    canvas.drawCircle(x, y, cell * 0.1f, fill)
                }
            }
            if (i == game.lastMove) {
                fill.color = HIGHLIGHT
                canvas.drawRect(x - cell * 0.13f, y - cell * 0.13f, x + cell * 0.13f, y + cell * 0.13f, fill)
            }
        }
        if (!game.over) drawCursor(canvas, cursor % 8 * cell, top + cursor / 8 * cell, cell)

        val footer = height - top - width
        val y = height - footer / 2
        val pad = width * 0.03f
        text.color = Color.WHITE
        text.textSize = footer * 0.62f
        drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
        drawText(canvas, context.getString(R.string.undo), width / 2f, y, Paint.Align.CENTER)
        drawText(canvas, context.getString(R.string.hints), width - pad, y, Paint.Align.RIGHT)
    }

    /** Black is solid; white has a ring inside, so they differ by more than brightness. */
    private fun drawDisc(canvas: Canvas, black: Boolean, x: Float, y: Float, r: Float) {
        fill.color = if (black) Color.BLACK else Color.WHITE
        canvas.drawCircle(x, y, r, fill)
        line.color = if (black) Color.WHITE else Color.BLACK
        line.strokeWidth = r * 0.1f
        canvas.drawCircle(x, y, if (black) r else r * 0.68f, line)
    }

    /** Yellow ring edged in black. */
    private fun drawCursor(canvas: Canvas, x: Float, y: Float, cell: Float) {
        val inset = cell * 0.05f
        for ((color, strokeWidth) in listOf(Color.BLACK to cell * 0.2f, HIGHLIGHT to cell * 0.12f)) {
            line.color = color
            line.strokeWidth = strokeWidth
            canvas.drawRect(x + inset, y + inset, x + cell - inset, y + cell - inset, line)
        }
    }

    private fun drawHeader(canvas: Canvas, height: Float) {
        val black = java.lang.Long.bitCount(game.black)
        val white = java.lang.Long.bitCount(game.white)
        val y = height * 0.3f
        val r = height * 0.22f
        val pad = width * 0.03f
        // A box around the side to move.
        if (!game.over) {
            line.color = HIGHLIGHT
            line.strokeWidth = height * 0.06f
            val x = if (game.blackToMove) 0f else width * 0.62f
            val edge = line.strokeWidth / 2
            canvas.drawRect(x + edge, edge, x + width * 0.38f - edge, y * 2 - edge, line)
        }
        drawDisc(canvas, true, pad * 1.5f + r, y, r)
        drawDisc(canvas, false, width - pad * 1.5f - r, y, r)
        text.color = Color.WHITE
        text.textSize = height * 0.46f
        drawText(canvas, "$black", pad * 3 + r * 2, y, Paint.Align.LEFT)
        drawText(canvas, "$white", width - pad * 3 - r * 2, y, Paint.Align.RIGHT)

        val skipped = if (game.blackToMove) R.string.white_passed else R.string.black_passed
        val status = when {
            game.over -> context.getString(
                if (black > white) R.string.black_wins else if (white > black) R.string.white_wins else R.string.draw,
            )
            game.passed -> context.getString(skipped)
            game.computerToMove -> context.getString(R.string.thinking)
            else -> context.getString(if (game.blackToMove) R.string.black_turn else R.string.white_turn)
        }
        text.color = if (game.over || game.passed) HIGHLIGHT else Color.WHITE
        text.textSize = height * 0.3f
        drawText(canvas, status, width / 2f, height * 0.8f, Paint.Align.CENTER)
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
