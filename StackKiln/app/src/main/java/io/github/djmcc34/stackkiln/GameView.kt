package io.github.djmcc34.stackkiln

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent

private val WALL = Color.parseColor("#6E4632")
private val MORTAR = Color.parseColor("#54331F")
private val WELL = Color.parseColor("#2A211B")
private val GRID = Color.parseColor("#3A2F27")
private val GUIDE = Color.parseColor("#C9B8A4")
private const val SAVE_KEY = "game"

private const val CELL = 24f
private const val WELL_LEFT = 4f
private const val SIDE = WELL_LEFT + COLUMNS * CELL + 4
private const val SIDE_CENTER = (SIDE + UNITS) / 2

/** Seconds a side key is held before it repeats, and between repeats. */
private const val REPEAT_WAIT = 0.21f
private const val REPEAT_EVERY = 0.065f

class GameView(context: Context) : LoopView(context, "stackkiln") {
    private val saved = prefs.getString(SAVE_KEY, null)?.let { Kiln.load(it) }
    private var game = saved ?: Kiln()
    override var started = saved != null
        private set
    private var repeat = 0f
    private var finished = false

    private val title = context.getString(R.string.app_name)
    private val pausedTitle = context.getString(R.string.paused)
    private val overTitle = context.getString(R.string.over)
    private val playHint = context.getString(R.string.play_hint)
    private val menuHint = context.getString(R.string.menu_hint)
    private val scoreLabel = context.getString(R.string.score)
    private val nextLabel = context.getString(R.string.next)
    private val heldLabel = context.getString(R.string.held)
    private val levelLabel = context.getString(R.string.level)
    private val chainLabel = context.getString(R.string.chain)
    private var overLine = ""
    private var bestText = bestLine()

    override val over get() = game.phase == Phase.OVER

    override fun newRun() {
        game = Kiln()
        started = true
        finished = false
        saveRun()
    }

    override fun saveRun() {
        val edit = prefs.edit()
        if (over || !started) edit.remove(SAVE_KEY) else edit.putString(SAVE_KEY, game.save())
        edit.apply()
    }

    override fun scoreLine(score: Score) = context.getString(R.string.score_line, score.points, score.extra)
    override fun bestLine() = context.getString(R.string.best_line, scores.list.firstOrNull()?.points ?: 0, bestExtra)

    override fun press(keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> side(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> side(1)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> game.rotate()
            KeyEvent.KEYCODE_5 -> game.drop()
            KeyEvent.KEYCODE_STAR -> game.swap()
        }
    }

    private fun side(step: Int) {
        game.move(step)
        repeat = REPEAT_WAIT
    }

    override fun step() {
        if (left != right) {
            repeat -= STEP
            if (repeat <= 0f) {
                game.move(if (left) -1 else 1)
                repeat = REPEAT_EVERY
            }
        }
        game.step(STEP, down)
        if (over && !finished) {
            finished = true
            overLine = scoreLine(Score(game.score, game.bestChain))
            finish(Score(game.score, game.bestChain))
            bestText = bestLine()
        }
    }

    override fun render(canvas: Canvas) {
        val top = (tall - VISIBLE_ROWS * CELL) / 2
        drawWall(canvas, top)
        for (i in HIDDEN_ROWS * COLUMNS until game.grid.size) {
            val block = game.grid[i]
            if (block == EMPTY) continue
            val x = WELL_LEFT + i % COLUMNS * CELL
            val y = top + (i / COLUMNS - HIDDEN_ROWS) * CELL
            if (game.firing[i]) drawFiring(canvas, block, x, y) else drawBlock(canvas, block, x, y, CELL)
        }
        if (game.phase == Phase.FALLING && started) drawPiece(canvas, top)
        if (game.phase == Phase.FIRING && game.chain > 1) {
            fill.color = INK
            canvas.drawRect(WELL_LEFT + 20, tall / 2 - 16, WELL_LEFT + COLUMNS * CELL - 20, tall / 2 + 16, fill)
            clear().add(chainLabel).add(" x").add(game.chain)
                .write(canvas, WELL_LEFT + COLUMNS * CELL / 2, tall / 2, 22f, GOLD, Paint.Align.CENTER)
        }
        drawSide(canvas, top)
        if (!running) when {
            over -> panel(canvas, overTitle, overLine, bestText, playHint)
            started -> panel(canvas, pausedTitle, bestText, menuHint, playHint)
            else -> panel(canvas, title, bestText, menuHint, playHint)
        }
    }

    private fun drawWall(canvas: Canvas, top: Float) {
        canvas.drawColor(WALL)
        fill.color = MORTAR
        var y = 0f
        var odd = false
        while (y < tall) {
            canvas.drawRect(0f, y, UNITS, y + 2, fill)
            var x = if (odd) 0f else 16f
            while (x < UNITS) {
                canvas.drawRect(x, y, x + 2, y + 14, fill)
                x += 32
            }
            odd = !odd
            y += 14
        }
        val right = WELL_LEFT + COLUMNS * CELL
        val bottom = top + VISIBLE_ROWS * CELL
        fill.color = GUIDE
        canvas.drawRect(WELL_LEFT - 2, top, right + 2, bottom + 2, fill)
        fill.color = WELL
        canvas.drawRect(WELL_LEFT, top, right, bottom, fill)
        fill.color = GRID
        for (c in 1 until COLUMNS) canvas.drawRect(WELL_LEFT + c * CELL, top, WELL_LEFT + c * CELL + 1, bottom, fill)
        for (r in 1 until VISIBLE_ROWS) canvas.drawRect(WELL_LEFT, top + r * CELL, right, top + r * CELL + 1, fill)
    }

    private fun drawBlock(canvas: Canvas, block: Int, x: Float, y: Float, size: Float) =
        stamp(canvas, Sprites.blocks[block - 1], x + size / 2, y + size, size / TILE_PIXELS)

    /** Fired blocks flash white, then shrink away. */
    private fun drawFiring(canvas: Canvas, block: Int, x: Float, y: Float) {
        val left = (game.timer / FIRE_SECONDS).coerceIn(0f, 1f)
        if (left > 0.4f) {
            drawBlock(canvas, block, x, y, CELL)
            if ((left * 12).toInt() % 2 == 0) {
                fill.color = Color.WHITE
                canvas.drawRect(x + 1, y + 1, x + CELL - 1, y + CELL - 1, fill)
            }
        } else {
            val size = CELL * left / 0.4f
            drawBlock(canvas, block, x + (CELL - size) / 2, y + (CELL - size) / 2, size)
        }
    }

    private fun drawPiece(canvas: Canvas, top: Float) {
        val fallen = game.landingRow() - game.row
        for (i in 0 until game.piece.size) {
            val x = WELL_LEFT + game.blockColumn(i) * CELL
            val y = top + (game.blockRow(i) - HIDDEN_ROWS) * CELL
            val landing = y + fallen * CELL
            if (fallen > 0 && landing >= top) {
                fill.color = GUIDE
                canvas.drawRect(x + 3, landing + 3, x + CELL - 3, landing + 5, fill)
                canvas.drawRect(x + 3, landing + CELL - 5, x + CELL - 3, landing + CELL - 3, fill)
                canvas.drawRect(x + 3, landing + 3, x + 5, landing + CELL - 3, fill)
                canvas.drawRect(x + CELL - 5, landing + 3, x + CELL - 3, landing + CELL - 3, fill)
            }
        }
        // Blocks still above the well peek over its edge.
        for (i in 0 until game.piece.size) drawBlock(
            canvas, game.piece.blocks[i],
            WELL_LEFT + game.blockColumn(i) * CELL, top + (game.blockRow(i) - HIDDEN_ROWS) * CELL, CELL,
        )
    }

    private fun drawSide(canvas: Canvas, top: Float) {
        label(canvas, scoreLabel, top + 8)
        box(canvas, top + 17, 24f)
        clear().add(game.score).write(canvas, SIDE_CENTER, top + 29, 16f, Color.WHITE, Paint.Align.CENTER)
        label(canvas, nextLabel, top + 56)
        box(canvas, top + 65, 60f)
        preview(canvas, game.next, top + 65)
        label(canvas, heldLabel, top + 140)
        box(canvas, top + 149, 60f)
        game.held?.let { preview(canvas, it, top + 149) }
        label(canvas, levelLabel, top + 224)
        box(canvas, top + 233, 24f)
        clear().add(game.level).write(canvas, SIDE_CENTER, top + 245, 16f, Color.WHITE, Paint.Align.CENTER)
    }

    private fun label(canvas: Canvas, name: String, centerY: Float) =
        clear().add(name).write(canvas, SIDE_CENTER, centerY, 14f, Color.WHITE, Paint.Align.CENTER)

    private fun box(canvas: Canvas, y: Float, height: Float) {
        fill.color = WELL
        canvas.drawRect(SIDE + 1, y, UNITS - 3, y + height, fill)
    }

    private fun preview(canvas: Canvas, piece: Piece, y: Float) {
        val size = 18f
        var minX = 0
        var maxX = 0
        var minY = 0
        for (i in 0 until piece.size) {
            minX = minOf(minX, piece.dx(i))
            maxX = maxOf(maxX, piece.dx(i))
            minY = minOf(minY, piece.dy(i))
        }
        val x0 = SIDE_CENTER - 1 - (maxX - minX + 1) * size / 2 - minX * size
        val y0 = y + 30 - (1 - minY) * size / 2 - minY * size
        for (i in 0 until piece.size) {
            drawBlock(canvas, piece.blocks[i], x0 + piece.dx(i) * size, y0 + piece.dy(i) * size, size)
        }
    }
}
