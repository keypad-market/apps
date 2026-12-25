package io.github.djmcc34.solitare

import android.app.AlertDialog
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.View

/** Draws the game and turns key presses into moves. The rules are in Klondike.kt. */
class GameView(context: Context, var game: Game, private val save: () -> Unit) : View(context) {
    private class Held(val pile: Int, val count: Int)

    // Highlight: the top row (stock, waste, gap, four foundations) or the seven columns.
    private var topRow = false
    private var col = 0
    private var count = 1 // how many cards of the column are highlighted
    private var held: Held? = null
    private var message: String? = null
    private var asking = game.board.isWon // the "you win" box is open
    private var cascade: WinCascade? = null

    private val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private var unit = 1f
    private var painter = CardPainter(unit)
    private val fill = Paint()
    private val cursor = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFF9100.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }

    private val pile
        get() = when {
            !topRow -> TABLEAU + col
            col >= 3 -> FOUNDATION + col - 3
            else -> col // STOCK or WASTE
        }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    // --- Keys ---

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val repeat = event.repeatCount > 0
        if (cascade != null) {
            // Ignore repeats, or still holding the winning key would skip it at once.
            if (!repeat) stopCascade()
            return true
        }
        val arrow = keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        if (repeat && !arrow) return super.onKeyDown(keyCode, event)
        val center = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_5

        if (keyCode == KeyEvent.KEYCODE_SOFT_LEFT || keyCode == KeyEvent.KEYCODE_SOFT_RIGHT || keyCode == KeyEvent.KEYCODE_MENU) {
            showMenu()
            return true
        }

        if (asking) {
            when {
                center -> newGame()
                keyCode == KeyEvent.KEYCODE_BACK -> asking = false
                else -> return super.onKeyDown(keyCode, event)
            }
            invalidate()
            return true
        }

        message = null
        when {
            center -> pickOrPlace()
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> moveSideways(-1)
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> moveSideways(+1)
            keyCode == KeyEvent.KEYCODE_DPAD_UP -> moveUp()
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> moveDown()
            keyCode == KeyEvent.KEYCODE_BACK && held != null -> held = null
            keyCode == KeyEvent.KEYCODE_1 -> play(game.board.draw(), "No cards left to draw")
            keyCode == KeyEvent.KEYCODE_2 -> sendToFoundation()
            keyCode == KeyEvent.KEYCODE_3 -> {
                held = null
                count = 1
                if (!game.undo()) message = "Nothing to undo"
            }
            keyCode == KeyEvent.KEYCODE_0 -> requestNewGame()
            keyCode == KeyEvent.KEYCODE_9 && debuggable -> startCascade()
            else -> return super.onKeyDown(keyCode, event)
        }
        save() // after every move, so a flat battery loses nothing
        invalidate()
        return true
    }

    private fun moveSideways(step: Int) {
        col = (col + step + 7) % 7
        if (topRow && col == 2) col += step // the gap
        count = 1
    }

    private fun moveUp() {
        if (topRow) return
        if (held == null && count < game.board.columns[col].up) {
            count++
        } else {
            topRow = true
            count = 1
            if (col == 2) col = 1
        }
    }

    private fun moveDown() {
        if (topRow) topRow = false else if (count > 1) count--
    }

    private fun pickOrPlace() {
        val h = held
        when {
            h != null && h.pile == pile -> held = null
            h != null -> {
                val next = game.board.move(h.pile, h.count, pile)
                if (next == null) message = "Can't go there" else play(next, "")
            }
            pile == STOCK -> play(game.board.draw(), "No cards left to draw")
            game.board.take(pile, count).isNotEmpty() -> held = Held(pile, count)
        }
    }

    private fun sendToFoundation() {
        val from = held?.pile ?: if (pile == STOCK) WASTE else pile
        play(game.board.move(from, 1, FOUNDATION), "Can't go up yet")
    }

    private fun play(next: Board?, failure: String) {
        held = null
        count = 1
        if (!game.play(next)) message = failure
        else if (game.board.isWon) startCascade()
    }

    private fun newGame() {
        game = Game()
        asking = false
        topRow = false
        col = 0
        count = 1
        held = null
        save()
        invalidate()
    }

    /** A won game has nothing to lose, so only an unfinished one asks, with "No" preselected. */
    private fun requestNewGame() {
        held = null
        if (game.board.isWon) return newGame()
        AlertDialog.Builder(context)
            .setMessage(R.string.confirm_new)
            .setPositiveButton(R.string.yes) { _, _ -> newGame() }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun showMenu() {
        val items = arrayOf(context.getString(R.string.new_game), context.getString(R.string.help))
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


    // --- Win animation ---

    private val tick = object : Runnable {
        override fun run() {
            val c = cascade ?: return
            if (c.step()) postOnAnimation(this) else stopCascade()
            invalidate()
        }
    }

    private fun startCascade() {
        held = null
        cascade = WinCascade(width, height, painter, unit, { columnX(3 + it) }, topY, ::drawBoard)
        postOnAnimation(tick)
    }

    /** Ends the animation if it is running, frees its bitmap and offers a new game. */
    fun stopCascade() {
        val c = cascade ?: return
        removeCallbacks(tick)
        cascade = null
        c.release()
        asking = true
        invalidate()
    }

    // --- Drawing ---

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        unit = w / 240f
        painter = CardPainter(unit)
        cursor.strokeWidth = 3 * unit
    }

    private val topY get() = 3 * unit
    private val columnsY get() = 53 * unit
    private val statusY get() = height - 15 * unit

    private fun columnX(i: Int) = i * width / 7f + unit

    /** Y of card [index] in [column], squeezed so the whole column ends above the status line. */
    private fun cardY(column: Column, index: Int): Float {
        val downStep = 5 * unit
        val room = statusY - unit - columnsY - painter.height - column.down * downStep
        val upStep = minOf(18 * unit, room / maxOf(column.up - 1, 1))
        return columnsY + minOf(index, column.down) * downStep + maxOf(index - column.down, 0) * upStep
    }

    override fun onDraw(canvas: Canvas) {
        cascade?.let { it.draw(canvas); return }
        drawBoard(canvas)
        drawCursor(canvas)
        drawStatus(canvas)
        if (asking) drawQuestion(canvas)
    }

    private fun drawBoard(canvas: Canvas) {
        val board = game.board
        canvas.drawColor(TABLE_COLOR)

        if (board.stock.isEmpty()) painter.slot(canvas, columnX(0), topY) else painter.back(canvas, columnX(0), topY)
        for (p in WASTE until TABLEAU) {
            val x = columnX(if (p == WASTE) 1 else p - FOUNDATION + 3)
            val card = board.take(p, 1).firstOrNull()
            if (card != null) painter.face(canvas, card, x, topY, background(p, 0))
            else painter.slot(canvas, x, topY, if (p == WASTE) null else p - FOUNDATION)
        }

        board.columns.forEachIndexed { i, column ->
            val x = columnX(i)
            if (column.cards.isEmpty()) painter.slot(canvas, x, columnsY)
            column.cards.forEachIndexed { j, card ->
                val y = cardY(column, j)
                if (j < column.down) painter.back(canvas, x, y)
                else painter.face(canvas, card, x, y, background(TABLEAU + i, column.cards.lastIndex - j))
            }
        }
    }

    /** Picked-up cards are yellow. [fromEnd] is 0 for a pile's last card. */
    private fun background(p: Int, fromEnd: Int) =
        held.let { if (it != null && it.pile == p && fromEnd < it.count) 0xFFFFE066.toInt() else Color.WHITE }

    private fun drawCursor(canvas: Canvas) {
        var top = topY
        var bottom = topY
        if (!topRow) {
            val column = game.board.columns[col]
            bottom = cardY(column, maxOf(column.cards.lastIndex, 0))
            top = cardY(column, maxOf(column.cards.size - count, 0))
        }
        val x = columnX(col)
        canvas.drawRoundRect(x, top, x + painter.width, bottom + painter.height, 3 * unit, 3 * unit, cursor)
    }

    private fun drawStatus(canvas: Canvas) {
        fill.color = Color.BLACK
        canvas.drawRect(0f, statusY, width.toFloat(), height.toFloat(), fill)
        val h = held
        val line = message ?: when {
            h != null -> "Holding ${h.count}   OK place   Back cancel"
            count > 1 -> "OK takes $count cards"
            else -> "1 draw   2 up   3 undo   0 new"
        }
        drawCentered(canvas, line, height - 4 * unit, 12f, Typeface.DEFAULT)
    }

    private fun drawQuestion(canvas: Canvas) {
        val middle = height / 2f
        fill.color = 0xEE000000.toInt()
        canvas.drawRect(15 * unit, middle - 45 * unit, width - 15 * unit, middle + 45 * unit, fill)
        drawCentered(canvas, "You win!", middle - 12 * unit, 26f, Typeface.DEFAULT_BOLD)
        drawCentered(canvas, "OK   new game", middle + 12 * unit, 15f, Typeface.DEFAULT)
        drawCentered(canvas, "Back   close", middle + 32 * unit, 15f, Typeface.DEFAULT)
    }

    private fun drawCentered(canvas: Canvas, line: String, y: Float, size: Float, face: Typeface) {
        text.textSize = size * unit
        text.typeface = face
        canvas.drawText(line, width / 2f, y, text)
    }
}
