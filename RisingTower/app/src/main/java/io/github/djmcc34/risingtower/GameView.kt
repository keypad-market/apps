package io.github.djmcc34.risingtower

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import kotlin.math.floor
import kotlin.math.sin

private val WALL = Color.parseColor("#2C2540")
private val BRICK = Color.parseColor("#372F4F")
private val WINDOW = Color.parseColor("#120E1C")
private val STONE = Color.parseColor("#C9C4DA")
private val STONE_SIDE = Color.parseColor("#7F789A")
private val WOOD = Color.parseColor("#D08B4C")
private val WOOD_SIDE = Color.parseColor("#8A5527")
private val METAL = Color.parseColor("#8FE0F2")
private val METAL_SIDE = Color.parseColor("#3C9DB8")
private val COIL = Color.parseColor("#FF6B5E")
private val LAVA = Color.parseColor("#FF6A1F")
private val LAVA_TOP = Color.parseColor("#FFE066")
private val LAVA_DEEP = Color.parseColor("#C93A12")
private const val SAVE_KEY = "climb"

class GameView(context: Context) : LoopView(context, "risingtower") {
    private val saved = prefs.getString(SAVE_KEY, null)?.let { Tower.load(it) }
    private var tower = saved ?: Tower()
    override var started = saved != null
        private set

    /** Height at the bottom of the screen; follows the climber smoothly. */
    private var camera = cameraGoal()

    private val title = context.getString(R.string.app_name)
    private val pausedTitle = context.getString(R.string.paused)
    private val overTitle = context.getString(R.string.over)
    private val playHint = context.getString(R.string.play_hint)
    private val menuHint = context.getString(R.string.menu_hint)
    private val floorLabel = context.getString(R.string.floor)
    private var overLine = ""
    private var bestText = bestLine()

    override val over get() = tower.over

    private fun cameraGoal() = maxOf(-60f, tower.y - 130f)

    override fun newRun() {
        tower = Tower()
        started = true
        camera = cameraGoal()
        saveRun()
    }

    override fun saveRun() {
        val edit = prefs.edit()
        if (over || !started) edit.remove(SAVE_KEY) else edit.putString(SAVE_KEY, tower.save())
        edit.apply()
    }

    override fun scoreLine(score: Score) = context.getString(R.string.score_line, score.points, score.extra)
    override fun bestLine() = context.getString(R.string.best_line, scores.list.firstOrNull()?.points ?: 0, bestExtra)

    override fun press(keyCode: Int) {
        if (keyCode == KeyEvent.KEYCODE_5) tower.useItem()
    }

    override fun step() {
        tower.step(STEP, left, right)
        camera += (cameraGoal() - camera) * 0.12f
        if (over) {
            overLine = scoreLine(Score(tower.points, tower.metres))
            finish(Score(tower.points, tower.metres))
            bestText = bestLine()
        }
    }

    private fun screenY(height: Float) = tall - (height - camera)

    override fun render(canvas: Canvas) {
        drawWall(canvas)
        for (n in maxOf(0, tower.rows - KEPT) until tower.rows) {
            val i = n % KEPT
            val y = screenY(tower.rowY[i])
            if (y < -40 || y > tall + 20) continue
            val x = tower.platformX(i)
            // Drawn again on the other side when it sticks out past an edge.
            drawPlatform(canvas, i, x, y)
            if (x < 40) drawPlatform(canvas, i, x + WIDE, y)
            if (x > WIDE - 40) drawPlatform(canvas, i, x - WIDE, y)
        }
        val image = if (tower.climb > 0f) Sprites.rising else Sprites.falling
        val y = screenY(tower.y)
        val mirror = tower.facing < 0
        stamp(canvas, image, tower.x, y, mirror = mirror)
        if (tower.x < 14) stamp(canvas, image, tower.x + WIDE, y, mirror = mirror)
        if (tower.x > WIDE - 14) stamp(canvas, image, tower.x - WIDE, y, mirror = mirror)
        drawFloor(canvas)
        drawHud(canvas)
        if (!running) when {
            over -> panel(canvas, overTitle, overLine, bestText, playHint)
            started -> panel(canvas, pausedTitle, bestText, menuHint, playHint)
            else -> panel(canvas, title, bestText, menuHint, playHint)
        }
    }

    /** Bricks scroll at half speed, so the wall looks further away. */
    private fun drawWall(canvas: Canvas) {
        canvas.drawColor(WALL)
        val scroll = camera / 2
        val first = floor(scroll / 20).toInt()
        for (n in first..first + (tall / 20).toInt() + 1) {
            val y = tall - (n * 20 - scroll)
            fill.color = BRICK
            var x = if (n % 2 == 0) 0f else -20f
            while (x < WIDE) {
                canvas.drawRect(x + 1, y - 19, x + 39, y - 1, fill)
                x += 40
            }
            if (n.mod(9) == 4) {
                fill.color = WINDOW
                val left = if (n.mod(18) == 4) 40f else 160f
                canvas.drawRect(left, y - 40, left + 24, y, fill)
                canvas.drawRect(left + 4, y - 46, left + 20, y - 40, fill)
            }
        }
    }

    /** Shape tells the kinds apart: plain slab, cracked, rails with arrows, or a coil on top. */
    private fun drawPlatform(canvas: Canvas, i: Int, x: Float, y: Float) {
        val half = tower.rowWidth[i] / 2
        val kind = tower.rowKind[i]
        if (tower.isThere(i)) {
            val shake = if (tower.rowCrumble[i] > 0f) sin(tower.clock * 70) * 2 else 0f
            val left = x - half + shake
            val right = x + half + shake
            fill.color = INK
            canvas.drawRect(left - 2, y - 2, right + 2, y + 12, fill)
            fill.color = when (kind) {
                Kind.CRUMBLING -> WOOD
                Kind.MOVING -> METAL
                else -> STONE
            }
            canvas.drawRect(left, y, right, y + 5, fill)
            fill.color = when (kind) {
                Kind.CRUMBLING -> WOOD_SIDE
                Kind.MOVING -> METAL_SIDE
                else -> STONE_SIDE
            }
            canvas.drawRect(left, y + 5, right, y + 10, fill)
            fill.color = INK
            when (kind) {
                Kind.CRUMBLING -> for (k in 1..3) {
                    val crack = left + (right - left) * k / 4
                    canvas.drawRect(crack - 1, y, crack + 1, y + 6, fill)
                    canvas.drawRect(crack + 1, y + 5, crack + 3, y + 10, fill)
                }
                Kind.MOVING -> for (k in 0..3) {
                    canvas.drawRect(left + 4 + k, y + 5 - k, left + 5 + k, y + 6 + k, fill)
                    canvas.drawRect(right - 5 - k, y + 5 - k, right - 4 - k, y + 6 + k, fill)
                }
                Kind.SPRING -> {
                    canvas.drawRect(x - 12, y - 9, x + 12, y, fill)
                    fill.color = COIL
                    canvas.drawRect(x - 10, y - 8, x + 10, y - 5, fill)
                    canvas.drawRect(x - 8, y - 3, x + 8, y - 1, fill)
                }
                Kind.SOLID -> Unit
            }
        } else {
            // Gone for now: corner marks show where it will come back.
            fill.color = WOOD_SIDE
            canvas.drawRect(x - half, y, x - half + 5, y + 3, fill)
            canvas.drawRect(x + half - 5, y, x + half, y + 3, fill)
        }
        val image = itemImage(tower.rowItem[i]) ?: return
        stamp(canvas, image, x, y - ITEM_ABOVE + 11 + sin(tower.clock * 4) * 2)
    }

    private fun itemImage(item: Item): Bitmap? = when (item) {
        Item.NONE -> null
        Item.SLOW -> Sprites.slow
        Item.DOUBLE -> Sprites.double
    }

    private fun drawFloor(canvas: Canvas) {
        val y = screenY(tower.floor)
        if (y > tall + 6) return
        fill.color = LAVA_DEEP
        canvas.drawRect(0f, y + 10, WIDE, tall, fill)
        var x = 0f
        while (x < WIDE) {
            val wave = sin(x / 18 + tower.clock * 3) * 4
            fill.color = LAVA_TOP
            canvas.drawRect(x, y + wave, x + 8, y + wave + 4, fill)
            fill.color = LAVA
            canvas.drawRect(x, y + wave + 4, x + 8, y + 16 + wave, fill)
            x += 8
        }
    }

    private fun drawHud(canvas: Canvas) {
        fill.color = INK
        canvas.drawRect(0f, 0f, UNITS, 24f, fill)
        clear().add(tower.metres).add(" m").write(canvas, 6f, 12f, 17f, Color.WHITE, Paint.Align.LEFT)
        clear().add(tower.points).write(canvas, UNITS - 6, 12f, 17f, GOLD, Paint.Align.RIGHT)
        itemImage(tower.item)?.let {
            clear().add("5").write(canvas, UNITS / 2 - 14, 12f, 17f, Color.WHITE, Paint.Align.CENTER)
            stamp(canvas, it, UNITS / 2 + 6, 21f)
        }
        // Off screen, the floor is only a number; it shows itself once close.
        val gap = camera - tower.floor
        if (gap > 0f && started) {
            clear().add(floorLabel).add(" ").add(((tower.y - tower.floor) / PER_METRE).toInt()).add(" m")
            write(canvas, UNITS / 2, tall - 9, 14f, LAVA_TOP, Paint.Align.CENTER)
        }
        if (tower.slow > 0f) {
            fill.color = METAL
            canvas.drawRect(0f, 24f, UNITS * tower.slow / SLOW_SECONDS, 28f, fill)
        }
    }
}
