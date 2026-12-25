package io.github.djmcc34.chess

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.chess.Game.State

private val BACKGROUND = Color.parseColor("#101820")
private val LIGHT = Color.parseColor("#E6D3AC")
private val DARK = Color.parseColor("#8C6D4A")
private val LAST_MOVE = Color.parseColor("#8042A5F5")
private val SELECTED = Color.parseColor("#4CAF50")
private val CHECK = Color.parseColor("#FF3B30")
private val TARGET = Color.parseColor("#00C853")
private val HIGHLIGHT = Color.parseColor("#FFD600")

private val PROMOTIONS = listOf(QUEEN, ROOK, BISHOP, KNIGHT)
private const val NONE = -1

/** Draws the game, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class GameView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("chess", Context.MODE_PRIVATE)
    private var game = prefs.getString("game", null)?.let { Game.load(it) } ?: Game()

    /** The color playing against the computer, or null for two players. */
    private var humanWhite: Boolean? =
        if (prefs.contains("humanWhite")) prefs.getBoolean("humanWhite", true) else null
    private var level = Level.entries.find { it.name == prefs.getString("level", null) } ?: Level.EASY
    private val flipped get() = humanWhite == false

    /** The running search, or null when the computer is not thinking. */
    private var search: Search? = null
    private var onScreen = false

    private var cursor = if (flipped) 12 else 52
    private var selected = NONE

    /** Where the selected pawn promotes while the player picks a piece, else NONE. */
    private var promoteTo = NONE
    private var choice = 0

    private val pieces = Pieces()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!prefs.contains("game")) chooseOpponent()
    }

    fun resume() {
        onScreen = true
        think()
    }

    fun pause() {
        onScreen = false
        cancelSearch()
    }

    private fun save() {
        val edit = prefs.edit().putString("game", game.save()).putString("level", level.name)
        humanWhite?.let { edit.putBoolean("humanWhite", it) } ?: edit.remove("humanWhite")
        edit.apply()
    }

    private fun cancelSearch() {
        search?.cancel()
        search = null
    }

    /** Starts the computer's move if it is its turn. Replaces any search already running. */
    private fun think() {
        cancelSearch()
        invalidate()
        val computersTurn = humanWhite != null && game.position.white != humanWhite
        if (!onScreen || !computersTurn || game.state != State.PLAYING) return
        val current = Search(level)
        val save = game.save()
        search = current
        Thread {
            // The search gets its own copy, so it never touches the board on screen.
            val move = current.bestMove(Game.load(save)!!.position)
            post { if (search === current) play(move) }
        }.start()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // Only movement repeats while a key is held.
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> move(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT -> move(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> move(0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (first) press()
            KeyEvent.KEYCODE_BACK -> if (first) {
                if (selected == NONE) return super.onKeyDown(keyCode, event)
                if (promoteTo != NONE) promoteTo = NONE else selected = NONE
            }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            KeyEvent.KEYCODE_1 -> if (first) undo()
            KeyEvent.KEYCODE_0 -> if (first) requestNewGame()
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    private fun move(rows: Int, cols: Int) {
        if (promoteTo != NONE) {
            choice = (choice + cols).coerceIn(PROMOTIONS.indices)
            return
        }
        val sign = if (flipped) -1 else 1
        val row = (cursor / 8 + rows * sign).coerceIn(0..7)
        val col = (cursor % 8 + cols * sign).coerceIn(0..7)
        cursor = row * 8 + col
    }

    private fun press() {
        if (search != null) return
        if (promoteTo != NONE) return play(moveOf(selected, promoteTo, PROMOTIONS[choice]))
        val piece = game.position.board[cursor]
        val moves = game.legalMoves.filter { fromOf(it) == selected && toOf(it) == cursor }
        when {
            moves.size > 1 -> {
                promoteTo = cursor
                choice = 0
            }
            moves.size == 1 -> play(moves[0])
            cursor == selected -> selected = NONE
            game.state == State.PLAYING && piece != 0 && piece > 0 == game.position.white -> selected = cursor
        }
    }

    private fun deselect() {
        selected = NONE
        promoteTo = NONE
    }

    private fun play(move: Int) {
        game.play(move)
        deselect()
        save()
        think()
    }

    private fun undo() {
        deselect()
        // Against the computer, go back to the human's own turn; otherwise one move.
        val moves = if (humanWhite == game.position.white) 2 else 1
        if (game.position.ply < moves) return
        repeat(moves) { game.undo() }
        save()
        think()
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
        if (game.position.ply == 0) return chooseOpponent()
        AlertDialog.Builder(context)
            .setMessage(R.string.confirm_new)
            .setPositiveButton(R.string.yes) { _, _ -> chooseOpponent() }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun chooseOpponent() = choose(R.string.opponent, R.array.opponents) { opponent ->
        if (opponent == 0) {
            newGame(null, level)
        } else {
            choose(R.string.color, R.array.colors) { newGame(it == 0, Level.entries[opponent - 1]) }
        }
    }

    /** Backing out of the list keeps the current game. */
    private fun choose(title: Int, items: Int, chosen: (Int) -> Unit) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setItems(items) { _, i -> chosen(i) }
            .show()
            .listView.requestFocus()
    }

    private fun newGame(humanWhite: Boolean?, level: Level) {
        this.humanWhite = humanWhite
        this.level = level
        game = Game()
        cursor = if (flipped) 12 else 52
        deselect()
        save()
        think()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val cell = width / 8f
        val top = height - width.toFloat()
        if (promoteTo == NONE) drawHud(canvas, top) else drawPromotion(canvas, top)

        val position = game.position
        val last = position.lastMove
        val checked = if (position.inCheck) position.king(position.white) else NONE
        val targets = game.legalMoves.filter { fromOf(it) == selected }.map(::toOf)
        for (square in 0..63) {
            val spot = if (flipped) 63 - square else square
            val x = spot % 8 * cell
            val y = top + spot / 8 * cell
            fill.color = when {
                square == checked -> CHECK
                square == selected -> SELECTED
                (square / 8 + square) % 2 == 0 -> LIGHT
                else -> DARK
            }
            canvas.drawRect(x, y, x + cell, y + cell, fill)
            if (last != null && (square == fromOf(last) || square == toOf(last)) && square != checked && square != selected) {
                fill.color = LAST_MOVE
                canvas.drawRect(x, y, x + cell, y + cell, fill)
            }
            val piece = position.board[square]
            if (square in targets) drawTarget(canvas, x, y, cell, piece != 0)
            // Under the piece, so the ring never cuts into it.
            if (square == cursor) drawHighlight(canvas, x, y, cell)
            if (piece != 0) pieces.draw(canvas, piece, x, y, cell)
        }
    }

    private fun drawHud(canvas: Canvas, hudHeight: Float) {
        val white = game.position.white
        val title = when (game.state) {
            State.PLAYING -> if (white) R.string.white_turn else R.string.black_turn
            State.CHECKMATE -> if (white) R.string.black_wins else R.string.white_wins
            else -> R.string.draw
        }
        val detail = when (game.state) {
            State.PLAYING -> when {
                search != null -> R.string.thinking
                game.position.inCheck -> R.string.check
                else -> R.string.help
            }
            State.CHECKMATE -> R.string.checkmate
            State.STALEMATE -> R.string.stalemate
            State.REPETITION -> R.string.repetition
            State.FIFTY_MOVES -> R.string.fifty_moves
            State.INSUFFICIENT -> R.string.insufficient
        }
        // The king of whoever moves next or has won, on a square-colored tile so both colors show.
        val shownWhite = if (game.state == State.CHECKMATE) !white else white
        val icon = hudHeight * 0.6f
        val pad = hudHeight * 0.1f
        fill.color = DARK
        canvas.drawRect(pad, pad * 2, pad + icon, pad * 2 + icon, fill)
        pieces.draw(canvas, if (shownWhite) KING else -KING, pad, pad * 2, icon)

        val x = pad * 2 + icon
        drawLine(canvas, title, x, hudHeight * 0.34f, hudHeight * 0.27f, Color.WHITE)
        drawLine(canvas, detail, x, hudHeight * 0.7f, hudHeight * 0.21f, HIGHLIGHT)
    }

    private fun drawPromotion(canvas: Canvas, hudHeight: Float) {
        drawLine(canvas, R.string.promote, hudHeight * 0.1f, hudHeight * 0.15f, hudHeight * 0.2f, Color.WHITE)
        val size = hudHeight * 0.7f
        val step = width / 4f
        for (i in PROMOTIONS.indices) {
            val x = i * step + (step - size) / 2
            val y = hudHeight - size
            fill.color = DARK
            canvas.drawRect(x, y, x + size, y + size, fill)
            if (i == choice) drawHighlight(canvas, x, y, size)
            pieces.draw(canvas, PROMOTIONS[i] * (if (game.position.white) 1 else -1), x, y, size)
        }
    }

    private fun drawLine(canvas: Canvas, string: Int, x: Float, centerY: Float, size: Float, color: Int) {
        val s = context.getString(string)
        text.color = color
        text.textSize = size
        // Shrinks long messages to fit instead of clipping them.
        text.textSize = size * minOf(1f, (width - x - 4) / text.measureText(s))
        canvas.drawText(s, x, centerY + text.textSize * 0.36f, text)
    }

    /** A dot on an empty square, or a frame around a piece that can be captured. */
    private fun drawTarget(canvas: Canvas, x: Float, y: Float, cell: Float, capture: Boolean) {
        if (capture) {
            val inset = cell * 0.07f
            line.color = TARGET
            line.strokeWidth = inset * 2
            canvas.drawRect(x + inset, y + inset, x + cell - inset, y + cell - inset, line)
        } else {
            fill.color = Color.BLACK
            canvas.drawCircle(x + cell / 2, y + cell / 2, cell * 0.22f, fill)
            fill.color = TARGET
            canvas.drawCircle(x + cell / 2, y + cell / 2, cell * 0.16f, fill)
        }
    }

    /** Yellow ring edged in black, so it stands out on both dark and light squares. */
    private fun drawHighlight(canvas: Canvas, x: Float, y: Float, cell: Float) {
        val edge = cell * 0.2f
        val inset = edge / 2
        line.color = Color.BLACK
        line.strokeWidth = edge
        canvas.drawRect(x + inset, y + inset, x + cell - inset, y + cell - inset, line)
        line.color = HIGHLIGHT
        line.strokeWidth = edge * 0.6f
        canvas.drawRect(x + inset, y + inset, x + cell - inset, y + cell - inset, line)
    }
}
