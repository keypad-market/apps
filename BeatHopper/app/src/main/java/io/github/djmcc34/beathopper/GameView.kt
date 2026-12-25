package io.github.djmcc34.beathopper

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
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

// === SECTION: Setup ===

private val OFFSETS = List(11) { (it - 5) * 20 }

/** Seconds the burst shows before the next try starts by itself. */
private const val BURST = 0.45f

/** Units across the shorter side of the screen; the art is sized in these. */
private const val UNITS = 240f

/** How far the ground's shadow reaches, and how thick its light edge is. */
private const val SHADOW = 4f
private const val EDGE = 3f

private const val INK = 0xFF2A1830.toInt()

/** Darker versions for light paper. */
private const val DEEP_GOLD = 0xFFEE9A00.toInt()
private const val DEEP_LEAF = 0xFF4E8F2B.toInt()
private const val DEEP_RED = 0xFFC2332F.toInt()
private const val BEAM = 0xB0FFF6E4.toInt()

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

    /** Where the cube runs, from the top of the screen. */
    private var ground = 211f
    private var backdrop: Backdrop? = null
    private var paper = PAPERS[0]

    /** Which way shadows fall: -1 while drawing upside down. */
    private var down = 1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    /** For the ground: with soft edges, thin lines would show between the columns. */
    private val flat = Paint()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val spike = Path()
    private val spikeLight = Path()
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
        spikeLight.moveTo(-0.42f, 0f)
        spikeLight.lineTo(0f, -0.85f)
        spikeLight.lineTo(0f, 0f)
        spikeLight.close()
        loadSong()
        updateTexts()
    }

    // === SECTION: Playing ===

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

    // === SECTION: Keys ===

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

    // === SECTION: Menu ===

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

    // === SECTION: Screen ===

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = measure()

    private fun measure() {
        if (width == 0) return
        val long = height * UNITS / width
        wide = if (sideways) long else UNITS
        tall = if (sideways) UNITS else long
        block = if (sideways) 20f else 18f
        ground = if (sideways) tall * 0.74f else tall * 0.66f
        backdrop = Backdrop(wide, tall, ground, width / UNITS)
    }

    override fun onDraw(canvas: Canvas) {
        val scale = width / UNITS
        canvas.scale(scale, scale)
        if (sideways) {
            // For holding the phone turned left, with the keys under the right thumb.
            canvas.translate(UNITS, 0f)
            canvas.rotate(90f)
        }
        val x = hopper.x
        val beat = hopper.beat
        val pulse = 1f - (beat - floor(beat))

        // New papers each section.
        val section = (index + beat.toInt() / SECTION) % PAPERS.size
        paper = PAPERS[section]
        backdrop?.draw(canvas, section, x, pulse)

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
                    'W' -> drawWingGate(canvas, left, line, column.base, DEEP_GOLD)
                    'E' -> drawWingGate(canvas, left, line, column.base, DEEP_LEAF)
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
        down = -1f
        draw()
        down = 1f
        canvas.restore()
    }

    // === SECTION: Level ===

    private fun drawColumn(canvas: Canvas, i: Int, left: Float, line: Float, up: Boolean) {
        val column = hopper.level.column(i, up)
        val right = left + block
        if (column.ground != PIT) {
            val top = line - column.ground * block
            // Far enough down to fill the screen from any height, also upside down.
            val bottom = top + 2 * tall
            flat.color = SHADE
            if (up) canvas.drawRect(left, top - SHADOW, right, top, flat)
            val after = hopper.level.column(i + 1, up).ground
            if (after < column.ground) {
                canvas.drawRect(right, top + SHADOW * down, right + SHADOW, minOf(bottom, line - after * block) + minOf(0f, SHADOW * down), flat)
            }
            flat.color = paper.ground
            canvas.drawRect(left, top, right, bottom, flat)
            // Specks in the paper, different in each column but always the same.
            fill.color = 0x14FFFFFF
            val speck = i * 37 % 11
            if (speck > 4) canvas.drawCircle(left + block / 2, top + 16 + i * 53 % 47, speck * 0.7f, fill)
            flat.color = CREAM
            canvas.drawRect(left, top, right, top + EDGE, flat)
            if (column.spike) drawSpike(canvas, left, top)
        }
        if (column.floats) {
            val top = line - column.slab * block
            val bottom = top + SLAB * block
            val from = if (hopper.level.column(i - 1, up).slab == column.slab) left else left + 1
            val to = if (hopper.level.column(i + 1, up).slab == column.slab) right else right - 1
            flat.color = SHADE
            canvas.drawRect(from + 3, top + 3 * down, to + 3, bottom + 3 * down, flat)
            flat.color = paper.ground
            canvas.drawRect(from, top, to, bottom, flat)
            flat.color = CREAM
            canvas.drawRect(from, top, to, top + EDGE, flat)
            if (column.slabSpike) drawSpike(canvas, left, top)
        }
        if (column.pad) {
            val top = line - column.top * block
            fill.color = SHADE
            canvas.drawArc(left + 3, top - 8 + 2 * down, right + 1, top + 8 + 2 * down, 180f, 180f, true, fill)
            fill.color = GOLD
            canvas.drawArc(left + 1, top - 8, right - 1, top + 8, 180f, 180f, true, fill)
        }
    }

    /** Folded paper: the light side is cream, so that spikes stand out from every hill. */
    private fun drawSpike(canvas: Canvas, left: Float, top: Float) {
        canvas.save()
        canvas.translate(left + block / 2, top)
        canvas.scale(block, block)
        canvas.translate(0.11f, 0.11f * down)
        fill.color = SHADE
        canvas.drawPath(spike, fill)
        canvas.translate(-0.11f, -0.11f * down)
        fill.color = RED
        canvas.drawPath(spike, fill)
        fill.color = CREAM
        canvas.drawPath(spikeLight, fill)
        canvas.restore()
    }

    /** The ceiling of a flying section, with whatever hangs from it. */
    private fun drawCover(canvas: Canvas, i: Int, left: Float, line: Float) {
        val bottom = line - hopper.level.column(i).cap * block
        val right = left + block
        val after = line - hopper.level.column(i + 1).cap * block
        flat.color = SHADE
        canvas.drawRect(left, bottom, right, bottom + SHADOW, flat)
        if (after < bottom) canvas.drawRect(right, maxOf(after, -tall) + SHADOW, right + SHADOW, bottom + SHADOW, flat)
        flat.color = paper.ground
        canvas.drawRect(left, -tall, right, bottom, flat)
        flat.color = CREAM
        canvas.drawRect(left, bottom - EDGE, right, bottom, flat)
    }

    /** A beam across the corridor with arrows pointing the way the cube will fall. */
    private fun drawGate(canvas: Canvas, left: Float, line: Float, i: Int) {
        val up = hopper.level.column(i).flipped
        val floor = line - hopper.level.column(i).base * block
        fill.color = BEAM
        canvas.drawRect(left, floor - ROOF * block, left + block, floor, fill)
        fill.color = if (up) DEEP_GOLD else DEEP_LEAF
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
        fill.color = BEAM
        canvas.drawRect(left, floor - SKY * block, left + block, floor, fill)
        fill.color = color
        for (k in 0 until SKY step 2) {
            val y = floor - (k + 1) * block
            canvas.drawOval(left + 1, y - 5, left + block * 0.6f, y, fill)
            canvas.drawOval(left + block * 0.4f, y - 5, left + block - 1, y, fill)
        }
    }

    private fun drawRing(canvas: Canvas, x: Float, y: Float, pulse: Float) {
        val size = block * (0.4f + pulse * 0.1f)
        stroke.strokeWidth = 7f
        stroke.color = SHADE
        canvas.drawCircle(x + 2, y + 2 * down, size, stroke)
        stroke.color = CREAM
        canvas.drawCircle(x, y, size, stroke)
        stroke.strokeWidth = 4f
        stroke.color = DEEP_GOLD
        canvas.drawCircle(x, y, size, stroke)
    }

    private fun drawFlag(canvas: Canvas, x: Float, ground: Float) {
        fill.color = paper.ground
        canvas.drawRect(x - 1, ground - 40, x + 1, ground, fill)
        fill.color = SHADE
        canvas.drawRect(x + 3, ground - 38, x + 19, ground - 26, fill)
        fill.color = LEAF
        canvas.drawRect(x + 1, ground - 40, x + 17, ground - 28, fill)
    }

    // === SECTION: Cube ===

    private fun drawCube(canvas: Canvas, x: Float, y: Float) {
        val half = block * 0.45f
        if (burst >= 0f) {
            // Torn to scraps.
            for (i in 0 until 9) {
                val angle = i * 0.698f
                val far = burst / BURST * block * 2.4f
                val size = half * 0.6f * (1 - burst / BURST) + 1
                canvas.save()
                canvas.translate(x + cos(angle) * far, y - half + sin(angle) * far)
                canvas.rotate(i * 40 + burst * 700)
                fill.color = if (i % 3 == 0) GOLD else if (i % 3 == 1) CREAM else LEAF
                canvas.drawRect(-size, -size, size, size, fill)
                canvas.restore()
            }
            return
        }
        canvas.save()
        canvas.translate(x + 3, y - half + 3 * down)
        canvas.rotate(hopper.turn)
        fill.color = SHADE
        canvas.drawRoundRect(-half, -half, half, half, 4f, 4f, fill)
        canvas.restore()
        canvas.save()
        canvas.translate(x, y - half)
        canvas.rotate(hopper.turn)
        if (hopper.flying) {
            // Leaf wings, raised while rising.
            fill.color = LEAF
            val lift = if (hopper.held) half * 0.7f else -half * 0.2f
            canvas.drawOval(-half * 2.4f, -half * 0.4f - lift, -half * 0.7f, half * 0.5f - lift, fill)
            canvas.drawOval(half * 0.7f, -half * 0.4f - lift, half * 2.4f, half * 0.5f - lift, fill)
        }
        fill.color = CREAM
        canvas.drawRoundRect(-half, -half, half, half, 4f, 4f, fill)
        // Leaves along the top show which way up the cube is.
        val inner = half - 1.5f
        fill.color = LEAF
        canvas.drawRoundRect(-inner, -inner, inner, inner, 3f, 3f, fill)
        fill.color = GOLD
        canvas.drawRect(-inner, -half * 0.4f, inner, inner - 3, fill)
        canvas.drawRoundRect(-inner, 0f, inner, inner, 3f, 3f, fill)
        fill.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(-half * 0.2f, half * 0.15f, half * 0.31f, fill)
        canvas.drawCircle(half * 0.5f, half * 0.15f, half * 0.31f, fill)
        fill.color = INK
        canvas.drawCircle(-half * 0.1f, half * 0.15f, half * 0.18f, fill)
        canvas.drawCircle(half * 0.6f, half * 0.15f, half * 0.18f, fill)
        canvas.restore()
    }

    // === SECTION: Bar and panel ===

    private fun drawHud(canvas: Canvas) {
        fill.color = SHADE
        canvas.drawRect(0f, HEADER, wide, HEADER + 3, fill)
        fill.color = paper.ground
        canvas.drawRect(0f, 0f, wide, HEADER, fill)
        write(canvas, triesText, 6f, 12f, 15f, CREAM, Paint.Align.LEFT)
        write(canvas, percentTexts[hopper.percent], wide - 6, 12f, 17f, GOLD, Paint.Align.RIGHT)
        val left = wide * 0.38f
        val length = wide * 0.38f
        fill.color = 0x44FFFFFF
        canvas.drawRoundRect(left, 8f, left + length, 16f, 4f, 4f, fill)
        fill.color = GOLD
        canvas.drawRoundRect(left, 8f, left + maxOf(8f, length * hopper.x / hopper.level.length), 16f, 4f, 4f, fill)
    }

    private fun drawPanel(canvas: Canvas) {
        val top = 30f
        val middle = wide / 2
        fill.color = SHADE
        canvas.drawRoundRect(middle - 110, top + 4, middle + 118, top + 104, 8f, 8f, fill)
        fill.color = CREAM
        canvas.drawRoundRect(middle - 114, top, middle + 114, top + 100, 8f, 8f, fill)
        val title = when {
            hopper.done -> context.getString(R.string.finished)
            else -> hopper.level.name
        }
        write(canvas, "◀", middle - 98, top + 20, 18f, INK, Paint.Align.CENTER)
        write(canvas, "▶", middle + 98, top + 20, 18f, INK, Paint.Align.CENTER)
        write(canvas, title, middle, top + 20, 21f, INK, Paint.Align.CENTER)
        write(canvas, bestText, middle, top + 43, 16f, INK, Paint.Align.CENTER)
        write(canvas, context.getString(R.string.menu_hint), middle, top + 62, 16f, INK, Paint.Align.CENTER)
        val hint = if (loading) R.string.loading else R.string.play_hint
        write(canvas, context.getString(hint), middle, top + 83, 16f, DEEP_RED, Paint.Align.CENTER)
    }

    private fun write(canvas: Canvas, s: String, x: Float, centerY: Float, size: Float, color: Int, align: Paint.Align) {
        text.textSize = size
        text.color = color
        text.textAlign = align
        canvas.drawText(s, x, centerY + size * 0.36f, text)
    }
}
