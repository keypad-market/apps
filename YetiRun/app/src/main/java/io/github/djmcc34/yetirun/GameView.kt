package io.github.djmcc34.yetirun

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

private val SNOW = Color.parseColor("#EEF4FC")
private val SHADOW = Color.parseColor("#9DB2CC")
private val TRACK = Color.parseColor("#BFCFE4")
private val RED = Color.parseColor("#D7263D")
private const val SAVE_KEY = "run"
private const val TRACKS = 64

/** Where the skier stands on screen, leaving two thirds of it to see what's coming. */
private const val SKIER_Y = 112f

class GameView(context: Context) : LoopView(context, "yetirun") {
    private var run = prefs.getString(SAVE_KEY, null)?.let { Run.load(it) } ?: Run(Random.nextInt())

    private val trackX = FloatArray(TRACKS)
    private val trackY = FloatArray(TRACKS)
    private var trackEnd = 0
    private var clock = 0f

    private val ski = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f
        color = INK
    }
    private val readyTitle = context.getString(R.string.app_name)
    private val pausedTitle = context.getString(R.string.paused)
    private val playHint = context.getString(R.string.play_hint)
    private val menuHint = context.getString(R.string.menu_hint)
    private val overTitle = context.getString(R.string.caught)
    private val yetiLabel = context.getString(R.string.yeti)
    private var overLine = ""
    private var bestText = bestLine()

    override val over get() = run.over
    override val started get() = run.y > 0f

    override fun newRun() {
        run = Run(Random.nextInt())
        trackX.fill(0f)
        trackY.fill(0f)
        saveRun()
    }

    override fun saveRun() {
        val edit = prefs.edit()
        // Once caught the run is over, even if its animation is cut short.
        if (run.isCaught) edit.remove(SAVE_KEY) else edit.putString(SAVE_KEY, run.save())
        edit.apply()
    }

    override fun scoreLine(score: Score) = context.getString(R.string.score_line, score.points, score.extra)
    override fun bestLine() = context.getString(R.string.best_line, scores.list.firstOrNull()?.points ?: 0, bestExtra)

    override fun press(keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> run.turn(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> run.turn(1)
            KeyEvent.KEYCODE_5 -> run.jump()
        }
    }

    override fun step() {
        val wasCaught = run.isCaught
        run.step(STEP, left, right, down, up)
        clock += STEP
        if (run.isCaught && !wasCaught) {
            overLine = scoreLine(Score(run.points, run.metres))
            finish(Score(run.points, run.metres))
            bestText = bestLine()
        }
        if (!run.inAir && abs(run.y - trackY[(trackEnd + TRACKS - 1) % TRACKS]) > 4f) {
            trackX[trackEnd] = run.x
            trackY[trackEnd] = run.y
            trackEnd = (trackEnd + 1) % TRACKS
        }
    }

    override fun render(canvas: Canvas) {
        canvas.drawColor(SNOW)
        val camX = run.x - UNITS / 2
        val camY = run.y - SKIER_Y
        canvas.save()
        canvas.translate(-camX, -camY)

        fill.color = TRACK
        for (i in 0 until TRACKS) {
            val x = trackX[i]
            val y = trackY[i]
            if (y > camY) {
                canvas.drawRect(x - 5, y - 2, x - 2, y + 2, fill)
                canvas.drawRect(x + 2, y - 2, x + 5, y + 2, fill)
            }
        }
        // Things uphill of the skier go behind them, the rest in front.
        drawThings(canvas, camX, camY, run.y - SKIER_Y - 10, run.y)
        if (run.isCaught) {
            drawCatch(canvas)
        } else {
            if (run.chased && run.yetiY <= run.y) drawYeti(canvas)
            drawSkier(canvas)
            if (run.chased && run.yetiY > run.y) drawYeti(canvas)
        }
        drawThings(canvas, camX, camY, run.y, camY + tall + 40)
        canvas.restore()

        drawHud(canvas)
        if (!running) when {
            run.isCaught -> panel(canvas, overTitle, overLine, bestText, playHint)
            started -> panel(canvas, pausedTitle, bestText, menuHint, playHint)
            else -> panel(canvas, readyTitle, bestText, menuHint, playHint)
        }
    }

    private fun drawThings(canvas: Canvas, camX: Float, camY: Float, from: Float, to: Float) {
        val firstColumn = floor((camX - 30) / CELL).toInt()
        val lastColumn = floor((camX + UNITS + 30) / CELL).toInt()
        val firstRow = floor((from - CELL) / CELL).toInt()
        val lastRow = floor(to / CELL).toInt()
        for (cy in firstRow..lastRow) for (cx in firstColumn..lastColumn) {
            val thing = run.thingAt(cx, cy)
            if (thing == Thing.NONE) continue
            val y = run.thingY(cx, cy)
            if (y <= from || y > to || y < camY - 4) continue
            val x = run.thingX(cx, cy)
            when (thing) {
                Thing.TREE -> stamp(canvas, Sprites.tree, x, y + 4)
                Thing.ROCK -> stamp(canvas, Sprites.rock, x, y + 6)
                Thing.MOGUL -> stamp(canvas, Sprites.mogul, x, y + 5)
                Thing.RAMP -> stamp(canvas, Sprites.ramp, x, y + 8)
                Thing.GATE -> {
                    stamp(canvas, Sprites.redFlag, x - GATE_HALF + 5, y + 2)
                    stamp(canvas, Sprites.blueFlag, x + GATE_HALF - 5, y + 2)
                }
                Thing.NONE -> Unit
            }
        }
    }

    private fun drawSkier(canvas: Canvas) {
        val x = run.x
        val ground = run.y
        if (run.crash > 0f) {
            fill.color = Color.WHITE
            canvas.drawCircle(x - 12, ground, 9f, fill)
            canvas.drawCircle(x + 12, ground + 2, 10f, fill)
            canvas.drawLine(x - 16, ground - 14, x - 6, ground + 2, ski)
            canvas.drawLine(x + 16, ground - 12, x + 4, ground - 2, ski)
            canvas.save()
            canvas.rotate(100f, x, ground - 8)
            stamp(canvas, Sprites.side, x, ground + 2)
            canvas.restore()
            drawStars(canvas, x, ground - 24, 14f)
            return
        }
        // Blinks while safe after a crash.
        if (run.safe > 0f && (run.safe * 10).toInt() % 2 == 0) return
        val y = ground - run.z
        if (run.inAir) {
            fill.color = SHADOW
            canvas.drawOval(x - 10, ground - 3, x + 10, ground + 3, fill)
        }
        val spinning = run.spin > 0f
        val heading = if (spinning) (clock * 24).toInt() % 7 - 3 else run.heading
        val angle = heading * 0.52f
        val dx = sin(angle) * 11
        val dy = cos(angle) * 11
        for (foot in -1..1 step 2) {
            val fx = x + foot * cos(angle) * 4
            val fy = y - foot * sin(angle) * 2
            canvas.drawLine(fx - dx * 0.7f, fy - dy * 0.7f, fx + dx, fy + dy, ski)
        }
        val image = when {
            abs(heading) >= 2 -> Sprites.side
            down || run.boost > 0f -> Sprites.tuck
            else -> Sprites.front
        }
        stamp(canvas, image, x, y + 2, mirror = heading < 0)
        if (run.boost > 0f) {
            for (i in -1..1) canvas.drawLine(x + i * 10, y - 34, x + i * 10, y - 46 - (clock * 60 + i * 5) % 10, ski)
        }
    }

    private fun drawYeti(canvas: Canvas) {
        val stride = (clock * 8).toInt() % 2
        fill.color = SHADOW
        canvas.drawOval(run.yetiX - 15, run.yetiY - 3, run.yetiX + 15, run.yetiY + 4, fill)
        val image = if (stride == 0) Sprites.yeti else Sprites.yetiArmsUp
        stamp(canvas, image, run.yetiX, run.yetiY - stride * 4, mirror = stride == 0)
    }

    /** A cartoon dust-up, then the yeti proudly carries the skier overhead. */
    private fun drawCatch(canvas: Canvas) {
        val x = run.x
        val y = run.y
        if (run.caught < 1.1f) {
            val shake = (run.caught * 20).toInt()
            for (i in 0 until 7) {
                val angle = i * 0.9f + shake
                fill.color = if (i % 2 == 0) SHADOW else Color.WHITE
                canvas.drawCircle(x + cos(angle) * 16, y - 14 + sin(angle) * 11, 13f, fill)
            }
            canvas.drawLine(x + 10, y - 30, x + 24, y - 44 + shake % 3 * 4, ski)
            canvas.drawLine(x - 12, y - 6, x - 28, y + 2 - shake % 3 * 4, ski)
            drawStars(canvas, x, y - 14, 30f)
            return
        }
        val hop = abs(sin(run.caught * 9)) * 7
        fill.color = SHADOW
        canvas.drawOval(x - 16, y - 3, x + 16, y + 4, fill)
        stamp(canvas, Sprites.yetiArmsUp, x, y - hop)
        canvas.save()
        canvas.rotate(90f, x, y - hop - 48)
        stamp(canvas, Sprites.side, x, y - hop - 37)
        canvas.restore()
    }

    private fun drawStars(canvas: Canvas, x: Float, y: Float, radius: Float) {
        for (i in 0 until 3) {
            val angle = clock * 6 + i * 2.1f
            val sx = x + cos(angle) * radius
            val sy = y + sin(angle) * radius * 0.4f
            fill.color = INK
            canvas.drawRect(sx - 4, sy - 2, sx + 4, sy + 2, fill)
            canvas.drawRect(sx - 2, sy - 4, sx + 2, sy + 4, fill)
            fill.color = GOLD
            canvas.drawRect(sx - 2, sy - 1, sx + 2, sy + 1, fill)
        }
    }

    private fun drawHud(canvas: Canvas) {
        fill.color = INK
        canvas.drawRect(0f, 0f, UNITS, 24f, fill)
        clear().add(run.metres).add(" m").write(canvas, 6f, 12f, 17f, Color.WHITE, Paint.Align.LEFT)
        clear().add(run.points).write(canvas, UNITS - 6, 12f, 17f, GOLD, Paint.Align.RIGHT)
        // Boosts left: filled or hollow arrows.
        for (i in 0 until MAX_BOOSTS) {
            val x = 101f + i * 15
            fill.color = Color.WHITE
            canvas.drawRect(x, 6f, x + 11, 18f, fill)
            fill.color = if (i < run.boosts) RED else INK
            canvas.drawRect(x + 2, 8f, x + 9, 16f, fill)
        }
        if (run.pop > 0f) {
            clear().add("+").add(run.popPoints)
                .write(canvas, UNITS / 2, SKIER_Y - 46 - (1.2f - run.pop) * 14, 18f, INK, Paint.Align.CENTER)
        }
        // The yeti is only on screen when close, so say how far off he is.
        if (run.chased && !run.isCaught) {
            fill.color = RED
            canvas.drawRect(0f, 24f, UNITS, 42f, fill)
            clear().add(yetiLabel).add(" ").add((run.yetiGap / PER_METRE).toInt()).add(" m")
                .write(canvas, UNITS / 2, 33f, 15f, Color.WHITE, Paint.Align.CENTER)
        }
    }
}
