package io.github.djmcc34.beathopper

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

private val INK = Color.parseColor("#0E0B1A")
private val GOLD = Color.parseColor("#FFC72C")
private val LEAF = 0xFF8CC63F.toInt()
private val SKIES = intArrayOf(0xFF1E3A6E.toInt(), 0xFF2B5B45.toInt(), 0xFF5A2A66.toInt(), 0xFF1C2140.toInt(), 0xFF6B1F2A.toInt(), 0xFF14505C.toInt())
private val OFFSETS = List(11) { (it - 5) * 20 }

/** Seconds the burst shows before the next try starts by itself. */
private const val BURST = 0.45f

/** Units across the shorter side of the screen; the art is sized in these. */
private const val UNITS = 240f

class GameView(context: Context) : View(context), Choreographer.FrameCallback {
    private val prefs = context.getSharedPreferences("beathopper", Context.MODE_PRIVATE)
    private var index = prefs.getInt("level", 0).coerceIn(LEVELS.indices)
    private var practice = prefs.getBoolean("practice", false)
    private var sideways = prefs.getBoolean("sideways", false)
    private var offsetMs = prefs.getInt("offset", 0)

    private var hopper = Hopper(LEVELS[index])
    private val player = Player()
    private var loading = false
    private var running = false
    private var holding = false
    private var tries = 1
    private var checkpoint = 0
    private var burst = -1f
    private var lastFrame = 0L
    private var keyDelay = 0f

    /** World height at the ground line; follows the level up and down. */
    private var camera = 0f

    private var wide = 240f
    private var tall = 320f
    private var block = 18f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val spike = Path()
    private val percentTexts = Array(101) { "$it%" }
    private var triesText = ""
    private var bestText = ""

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        spike.moveTo(-0.42f, 0f)
        spike.lineTo(0f, -0.85f)
        spike.lineTo(0.42f, 0f)
        spike.close()
        loadSong()
        updateTexts()
    }

    private val bestKey get() = bestKey(practice, index)
    private val best get() = prefs.getInt(bestKey, 0)

    /** "2" because the levels were rebuilt; bests of the old ones do not count for these. */
    private fun bestKey(practice: Boolean, level: Int) = (if (practice) "practice2-" else "best2-") + level

    private fun updateTexts() {
        triesText = context.getString(R.string.tries, tries)
        bestText = context.getString(if (practice) R.string.best_practice else R.string.best, best)
    }

    private fun loadSong() {
        loading = true
        val wanted = index
        thread {
            val song = compose(LEVELS[wanted])
            post {
                if (wanted != index) return@post
                player.load(song)
                loading = false
                invalidate()
            }
        }
    }

    fun release() = player.release()

    fun pause() {
        if (running) {
            running = false
            keepScreenOn = false
            player.pause()
            Choreographer.getInstance().removeFrameCallback(this)
            saveBest()
        }
        holding = false
        invalidate()
    }

    private fun play() {
        if (loading) return
        if (hopper.done) toStart()
        if (burst >= 0f) respawn()
        running = true
        keepScreenOn = true
        startMusic()
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun startMusic() {
        player.applyMeasuredDelay()
        player.playFrom((hopper.beat * framesPerBeat(hopper.level)).toInt())
        lastFrame = System.nanoTime()
    }

    private fun toStart() {
        checkpoint = 0
        tries = 1
        burst = -1f
        hopper.startAt(0)
        camera = cameraGoal()
        updateTexts()
    }

    private fun respawn() {
        burst = -1f
        hopper.startAt(if (practice) checkpoint else 0)
        camera = cameraGoal()
    }

    /** Looks two blocks ahead; flying needs half a block more room above. */
    private fun cameraGoal(): Float {
        val column = hopper.level.column(hopper.x.toInt() + 2)
        return if (column.flying) column.base + 0.5f else column.base.toFloat()
    }

    private fun saveBest() {
        if (hopper.percent <= best) return
        prefs.edit().putInt(bestKey, hopper.percent).apply()
        updateTexts()
    }

    override fun doFrame(now: Long) {
        if (!running) return
        if (burst >= 0f) {
            burst += (now - lastFrame) / 1e9f
            lastFrame = now
            if (burst > BURST) {
                tries++
                respawn()
                updateTexts()
                startMusic()
            }
        } else {
            advance(now)
            val passed = ((now - lastFrame) / 1e9f).coerceIn(0f, 0.1f)
            if (burst < 0f) lastFrame = now
            camera += (cameraGoal() - camera) * (1 - exp(-passed * 7))
        }
        invalidate()
        if (running) Choreographer.getInstance().postFrameCallback(this)
    }

    /** Runs the cube up to the beat now being heard. */
    private fun advance(now: Long) {
        val seconds = player.heard(now) - offsetMs / 1000.0
        val target = (seconds * hopper.level.bpm / 60 * TICKS_PER_BEAT).toInt()
        // After a hiccup, skip at most a quarter second instead of hopping blindly through spikes.
        if (target - hopper.ticks > TICKS_PER_BEAT / 2) return startMusic()
        while (hopper.ticks < target && !hopper.dead && !hopper.done) hopper.step(holding)
        val beat = hopper.beat.toInt()
        if (practice && beat % SECTION == 0 && beat < hopper.level.beats.length) checkpoint = maxOf(checkpoint, beat)
        if (hopper.dead) {
            burst = 0f
            lastFrame = now
            player.pause()
            saveBest()
        } else if (hopper.done) {
            saveBest()
            running = false
            keepScreenOn = false
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) pause()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (running) {
                    holding = true
                    keyDelay += (SystemClock.uptimeMillis() - event.eventTime - keyDelay) * 0.2f
                } else {
                    play()
                }
            }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) {
                // One press pauses; pressing again opens the menu.
                if (running) pause() else showMenu()
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> if (first && !running) choose(index - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> if (first && !running) choose(index + 1)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> holding = false
            else -> return super.onKeyUp(keyCode, event)
        }
        return true
    }

    private fun choose(level: Int) {
        val next = level.mod(LEVELS.size)
        if (next != index) {
            index = next
            prefs.edit().putInt("level", index).apply()
            hopper = Hopper(LEVELS[index])
            loadSong()
        }
        toStart()
        invalidate()
    }

    private fun showMenu() {
        val items = arrayOf(
            context.getString(R.string.restart),
            context.getString(R.string.level),
            context.getString(if (practice) R.string.practice_on else R.string.practice_off),
            context.getString(if (sideways) R.string.view_sideways else R.string.view_upright),
            context.getString(R.string.timing, offsetMs),
            context.getString(R.string.help),
        )
        AlertDialog.Builder(context).setItems(items) { _, item ->
            when (item) {
                0 -> toStart()
                1 -> chooseLevel()
                2 -> {
                    practice = !practice
                    prefs.edit().putBoolean("practice", practice).apply()
                    toStart()
                }
                3 -> {
                    sideways = !sideways
                    prefs.edit().putBoolean("sideways", sideways).apply()
                    measure()
                }
                4 -> chooseOffset()
                5 -> AlertDialog.Builder(context).setTitle(R.string.help).setMessage(R.string.help_text)
                    .setPositiveButton(R.string.ok, null).show()
            }
            invalidate()
        }.show()
    }

    private fun chooseLevel() {
        val names = LEVELS.mapIndexed { i, level ->
            context.getString(
                R.string.level_line, i + 1, level.name,
                prefs.getInt(bestKey(false, i), 0), prefs.getInt(bestKey(true, i), 0),
            )
        }.toTypedArray()
        AlertDialog.Builder(context).setSingleChoiceItems(names, index) { dialog, item ->
            dialog.dismiss()
            choose(item)
        }.show()
    }

    private fun chooseOffset() {
        val names = OFFSETS.map { context.getString(R.string.offset_line, it) }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.delays, player.delayMs, keyDelay.toInt()))
            .setSingleChoiceItems(names, OFFSETS.indexOf(offsetMs)) { dialog, item ->
                dialog.dismiss()
                offsetMs = OFFSETS[item]
                prefs.edit().putInt("offset", offsetMs).apply()
            }.show()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = measure()

    private fun measure() {
        if (width == 0) return
        val long = height * UNITS / width
        wide = if (sideways) long else UNITS
        tall = if (sideways) UNITS else long
        block = if (sideways) 20f else 18f
    }

    override fun onDraw(canvas: Canvas) {
        val scale = width / UNITS
        canvas.scale(scale, scale)
        if (sideways) {
            // For holding the phone turned left, with the keys under the right thumb.
            canvas.translate(UNITS, 0f)
            canvas.rotate(90f)
        }
        val ground = if (sideways) tall * 0.74f else tall * 0.66f
        val x = hopper.x
        val beat = hopper.beat
        val pulse = 1f - (beat - floor(beat))

        // A new color each section.
        canvas.drawColor(SKIES[(index + beat.toInt() / SECTION) % SKIES.size])
        fill.color = 0x22FFFFFF
        for (i in 0..6) {
            // Bars in the distance move slowly and bounce on the beat.
            val left = (i * 60f - x * 5).mod(420f) - 60
            val height = 40 + i * 37 % 60 + pulse * 14
            canvas.drawRect(left, ground - height, left + 40, ground, fill)
        }

        val cubeAt = wide * 0.18f
        val first = floor(x - cubeAt / block).toInt()
        val last = floor(x + (wide - cubeAt) / block).toInt()
        val line = ground + camera * block
        for (i in first..last) {
            val column = hopper.level.column(i)
            val left = cubeAt + (i - x) * block
            drawColumn(canvas, i, left, line, up = false)
            if (column.flipped) mirrored(canvas, line, column.ceiling) { drawColumn(canvas, i, left, line, up = true) }
            if (column.flying) drawCover(canvas, i, left, line)
            if (i in 0 until hopper.level.length && i % BLOCKS_PER_BEAT == 0) {
                when (hopper.level.beats[i / BLOCKS_PER_BEAT]) {
                    'F' -> drawGate(canvas, left, line, i)
                    'W' -> drawWingGate(canvas, left, line, column.base, GOLD)
                    'E' -> drawWingGate(canvas, left, line, column.base, LEAF)
                }
            }
        }
        for (n in floor(first / 4f).toInt()..last / BLOCKS_PER_BEAT) {
            val height = hopper.level.ring(n)
            if (height == PIT) continue
            val at = n * BLOCKS_PER_BEAT
            val ringX = cubeAt + (at + RING_X - x) * block
            if (hopper.level.column(at).flipped) {
                mirrored(canvas, line, hopper.level.column(at).ceiling) { drawRing(canvas, ringX, line - (height + RING_Y) * block, pulse) }
            } else {
                drawRing(canvas, ringX, line - (height + RING_Y) * block, pulse)
            }
        }
        if (practice && checkpoint > 0) {
            val at = checkpoint * BLOCKS_PER_BEAT
            drawFlag(canvas, cubeAt + (at - x) * block, line - hopper.level.column(at).base * block)
        }
        if (hopper.flipped) {
            mirrored(canvas, line, hopper.ceiling) { drawCube(canvas, cubeAt, line - hopper.y * block) }
        } else {
            drawCube(canvas, cubeAt, line - hopper.y * block)
        }
        drawHud(canvas)
        if (!running) drawPanel(canvas)
    }

    /** Draws upside down, so that heights count down from the [ceiling]. [line] is where height 0 is on screen. */
    private inline fun mirrored(canvas: Canvas, line: Float, ceiling: Int, draw: () -> Unit) {
        canvas.save()
        canvas.scale(1f, -1f, 0f, line - ceiling * block / 2)
        draw()
        canvas.restore()
    }

    private fun drawColumn(canvas: Canvas, i: Int, left: Float, line: Float, up: Boolean) {
        val column = hopper.level.column(i, up)
        val right = left + block
        if (column.ground != PIT) {
            val top = line - column.ground * block
            // Far enough down to fill the screen from any height, also upside down.
            val bottom = top + 2 * tall
            fill.color = INK
            canvas.drawRect(left, top, right + 0.5f, bottom, fill)
            fill.color = Color.WHITE
            canvas.drawRect(left, top, right + 0.5f, top + 2, fill)
            // White edges wherever the ground steps, so walls and pits stand out.
            val before = hopper.level.column(i - 1, up).ground
            val after = hopper.level.column(i + 1, up).ground
            if (before < column.ground) canvas.drawRect(left, top, left + 2, minOf(bottom, line - before * block), fill)
            if (after < column.ground) canvas.drawRect(right - 2, top, right, minOf(bottom, line - after * block), fill)
            if (column.spike) drawSpike(canvas, left, top)
        }
        if (column.floats) {
            val top = line - column.slab * block
            val bottom = top + SLAB * block
            fill.color = Color.WHITE
            canvas.drawRect(left, top, right + 0.5f, bottom, fill)
            fill.color = LEAF
            val from = if (hopper.level.column(i - 1, up).slab == column.slab) left else left + 1.5f
            val to = if (hopper.level.column(i + 1, up).slab == column.slab) right + 0.5f else right - 1.5f
            canvas.drawRect(from, top + 2, to, bottom - 1.5f, fill)
            if (column.slabSpike) drawSpike(canvas, left, top)
        }
        if (column.pad) {
            val top = line - column.top * block
            fill.color = GOLD
            canvas.drawArc(left + 1, top - 7, right - 1, top + 7, 180f, 180f, true, fill)
        }
    }

    private fun drawSpike(canvas: Canvas, left: Float, top: Float) {
        canvas.save()
        canvas.translate(left + block / 2, top)
        canvas.scale(block, block)
        fill.color = Color.WHITE
        canvas.drawPath(spike, fill)
        canvas.scale(0.55f, 0.55f)
        canvas.translate(0f, -0.2f)
        fill.color = INK
        canvas.drawPath(spike, fill)
        canvas.restore()
    }

    /** The ceiling of a flying section, with whatever hangs from it. */
    private fun drawCover(canvas: Canvas, i: Int, left: Float, line: Float) {
        val bottom = line - hopper.level.column(i).cap * block
        val right = left + block
        fill.color = INK
        canvas.drawRect(left, -tall, right + 0.5f, bottom, fill)
        fill.color = Color.WHITE
        canvas.drawRect(left, bottom - 2, right + 0.5f, bottom, fill)
        val before = line - hopper.level.column(i - 1).cap * block
        val after = line - hopper.level.column(i + 1).cap * block
        if (before < bottom) canvas.drawRect(left, maxOf(before, -tall), left + 2, bottom, fill)
        if (after < bottom) canvas.drawRect(right - 2, maxOf(after, -tall), right, bottom, fill)
    }

    /** A beam across the corridor with arrows pointing the way the cube will fall. */
    private fun drawGate(canvas: Canvas, left: Float, line: Float, i: Int) {
        val up = hopper.level.column(i).flipped
        val floor = line - hopper.level.column(i).base * block
        fill.color = 0x44FFFFFF
        canvas.drawRect(left, floor - ROOF * block, left + block, floor, fill)
        fill.color = if (up) GOLD else LEAF
        for (k in 0 until ROOF step 2) {
            canvas.save()
            canvas.translate(left + block / 2, floor - (k + 1) * block)
            canvas.scale(block, if (up) block else -block)
            canvas.translate(0f, 0.42f)
            canvas.drawPath(spike, fill)
            canvas.restore()
        }
    }

    /** Where flying starts (gold) or ends (green). */
    private fun drawWingGate(canvas: Canvas, left: Float, line: Float, base: Int, color: Int) {
        val floor = line - base * block
        fill.color = 0x44FFFFFF
        canvas.drawRect(left, floor - SKY * block, left + block, floor, fill)
        fill.color = color
        for (k in 0 until SKY step 2) {
            val y = floor - (k + 1) * block
            canvas.drawOval(left + 1, y - 5, left + block * 0.6f, y, fill)
            canvas.drawOval(left + block * 0.4f, y - 5, left + block - 1, y, fill)
        }
    }

    private fun drawRing(canvas: Canvas, x: Float, y: Float, pulse: Float) {
        fill.color = Color.WHITE
        canvas.drawCircle(x, y, block * (0.42f + pulse * 0.14f), fill)
        fill.color = GOLD
        canvas.drawCircle(x, y, block * 0.36f, fill)
        fill.color = INK
        canvas.drawCircle(x, y, block * 0.17f, fill)
    }

    private fun drawFlag(canvas: Canvas, x: Float, ground: Float) {
        fill.color = Color.WHITE
        canvas.drawRect(x - 1, ground - 40, x + 1, ground, fill)
        fill.color = GOLD
        canvas.drawRect(x + 1, ground - 40, x + 17, ground - 28, fill)
    }

    private fun drawCube(canvas: Canvas, x: Float, y: Float) {
        val half = block * 0.45f
        if (burst >= 0f) {
            for (i in 0 until 8) {
                val angle = i * 0.785f
                val far = burst / BURST * block * 2.4f
                val size = half * 0.5f * (1 - burst / BURST) + 1
                val px = x + cos(angle) * far
                val py = y - half + sin(angle) * far
                fill.color = if (i % 2 == 0) GOLD else Color.WHITE
                canvas.drawRect(px - size, py - size, px + size, py + size, fill)
            }
            return
        }
        canvas.save()
        canvas.translate(x, y - half)
        canvas.rotate(hopper.turn)
        if (hopper.flying) {
            // Leaf wings, raised while rising.
            fill.color = LEAF
            val lift = if (hopper.held) half * 0.7f else -half * 0.2f
            canvas.drawOval(-half * 2.2f, -half * 0.3f - lift, -half * 0.7f, half * 0.4f - lift, fill)
            canvas.drawOval(half * 0.7f, -half * 0.3f - lift, half * 2.2f, half * 0.4f - lift, fill)
        }
        fill.color = Color.WHITE
        canvas.drawRect(-half, -half, half, half, fill)
        fill.color = GOLD
        canvas.drawRect(-half + 1.5f, -half + 1.5f, half - 1.5f, half - 1.5f, fill)
        // Leaves along the top show which way up the cube is.
        fill.color = LEAF
        canvas.drawRect(-half + 1.5f, -half + 1.5f, half - 1.5f, -half * 0.45f, fill)
        fill.color = Color.WHITE
        canvas.drawCircle(-half * 0.2f, half * 0.1f, half * 0.27f, fill)
        canvas.drawCircle(half * 0.45f, half * 0.1f, half * 0.27f, fill)
        fill.color = INK
        canvas.drawCircle(-half * 0.1f, half * 0.1f, half * 0.14f, fill)
        canvas.drawCircle(half * 0.55f, half * 0.1f, half * 0.14f, fill)
        canvas.restore()
    }

    private fun drawHud(canvas: Canvas) {
        fill.color = INK
        canvas.drawRect(0f, 0f, wide, 24f, fill)
        write(canvas, triesText, 6f, 12f, 15f, Color.WHITE, Paint.Align.LEFT)
        write(canvas, percentTexts[hopper.percent], wide - 6, 12f, 17f, GOLD, Paint.Align.RIGHT)
        val left = wide * 0.38f
        val length = wide * 0.38f
        fill.color = Color.WHITE
        canvas.drawRect(left, 8f, left + length, 16f, fill)
        fill.color = INK
        canvas.drawRect(left + 1, 9f, left + length - 1, 15f, fill)
        fill.color = GOLD
        canvas.drawRect(left + 1, 9f, left + 1 + (length - 2) * hopper.x / hopper.level.length, 15f, fill)
    }

    private fun drawPanel(canvas: Canvas) {
        val top = 30f
        val middle = wide / 2
        fill.color = Color.WHITE
        canvas.drawRect(middle - 114, top, middle + 114, top + 100, fill)
        fill.color = INK
        canvas.drawRect(middle - 111, top + 3, middle + 111, top + 97, fill)
        val title = when {
            hopper.done -> context.getString(R.string.finished)
            else -> hopper.level.name
        }
        write(canvas, "◀", middle - 98, top + 20, 18f, Color.WHITE, Paint.Align.CENTER)
        write(canvas, "▶", middle + 98, top + 20, 18f, Color.WHITE, Paint.Align.CENTER)
        write(canvas, title, middle, top + 20, 21f, Color.WHITE, Paint.Align.CENTER)
        write(canvas, bestText, middle, top + 43, 16f, Color.WHITE, Paint.Align.CENTER)
        write(canvas, context.getString(R.string.menu_hint), middle, top + 62, 16f, Color.WHITE, Paint.Align.CENTER)
        val hint = if (loading) R.string.loading else R.string.play_hint
        write(canvas, context.getString(hint), middle, top + 83, 16f, GOLD, Paint.Align.CENTER)
    }

    private fun write(canvas: Canvas, s: String, x: Float, centerY: Float, size: Float, color: Int, align: Paint.Align) {
        text.textSize = size
        text.color = color
        text.textAlign = align
        canvas.drawText(s, x, centerY + size * 0.36f, text)
    }
}
