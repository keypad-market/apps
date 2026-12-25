package io.github.djmcc34.yetirun

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/** The hill is a grid of cells this wide, each holding at most one thing. */
const val CELL = 60
const val PER_METRE = 10f
const val YETI_METRES = 800
const val MAX_BOOSTS = 3
const val SIDEWAYS = 3
const val CATCH_SECONDS = 3f

private const val GRAVITY = 300f
private const val HOP = 110f
private const val MOGUL_HOP = 70f
private const val RAMP_JUMP = 190f
private const val SPIN_SECONDS = 0.45f
private const val BOOST_SECONDS = 2f
private const val BOOST_SPEED = 320f
private const val TUCK_SPEED = 232f
private const val BRAKE_SPEED = 45f
private const val CRASH_SECONDS = 1.2f
private const val SAFE_SECONDS = 1f
private const val YETI_SPEED = 125f
private const val YETI_GAIN = 2.2f
private const val YETI_FAR = 260f
private const val TURN_REPEAT = 0.16f
const val GATE_HALF = 24f
const val GATE_POINTS = 50
const val TRICK_POINTS = 100

// By steps away from straight down: 0, 25, 55 and 90 degrees.
private val SPEED = floatArrayOf(160f, 150f, 110f, 0f)
private val ACROSS = floatArrayOf(0f, 0.42f, 0.82f, 1f)
private val DOWNHILL = floatArrayOf(1f, 0.91f, 0.57f, 0f)

enum class Thing { NONE, TREE, ROCK, MOGUL, RAMP, GATE }

/** One ski run. Units are drawing pixels and seconds; y grows downhill, z is height above the snow. */
class Run(val seed: Int) {
    var x = 0f
    var y = 0f
    var z = 0f
    var speed = 0f

    /** Steps from straight down, negative to the left. */
    var heading = 0
    var bonus = 0
    var boosts = 2
    var gates = 0

    var boost = 0f
        private set
    var crash = 0f
        private set
    var safe = 0f
        private set

    /** Above 0 while a trick turns, counting down. */
    var spin = 0f
        private set

    var chased = false
    var yetiX = 0f
    var yetiY = 0f
    var yetiSpeed = YETI_SPEED

    /** Seconds since the yeti caught the skier, or below 0. */
    var caught = -1f
        private set

    /** The last bonus won and how long to keep showing it. */
    var popPoints = 0
        private set
    var pop = 0f
        private set

    private var climb = 0f
    private var bigAir = false
    private var tricks = 0
    private var turnWait = 0f

    val metres get() = (y / PER_METRE).toInt()
    val points get() = metres + bonus
    val inAir get() = z > 0f || climb > 0f
    val isCaught get() = caught >= 0f
    val over get() = caught >= CATCH_SECONDS
    val yetiGap get() = hypot(x - yetiX, y - yetiY)

    private fun hash(cx: Int, cy: Int): Int {
        var h = seed xor cx * 374761393 xor cy * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        h = (h xor (h ushr 16)) * -2048144789
        return h xor (h ushr 15)
    }

    fun thingAt(cx: Int, cy: Int): Thing {
        if (cy < 5) return Thing.NONE
        val roll = hash(cx, cy) and 1023
        // The forest thickens over the first 1500 m or so.
        val trees = minOf(290, 130 + cy / 2)
        return when {
            roll < trees -> Thing.TREE
            roll < trees + 75 -> Thing.ROCK
            roll < trees + 150 -> Thing.MOGUL
            roll < trees + 200 -> Thing.RAMP
            roll < trees + 265 -> Thing.GATE
            else -> Thing.NONE
        }
    }

    fun thingX(cx: Int, cy: Int) = cx * CELL + CELL / 2f + (hash(cx, cy) ushr 10 and 31) - 15.5f
    fun thingY(cx: Int, cy: Int) = cy * CELL + CELL / 2f + (hash(cx, cy) ushr 16 and 31) - 15.5f

    /** Turns one step on the snow, or spins in a big jump. */
    fun turn(side: Int) {
        turnWait = TURN_REPEAT * 1.6f
        if (isCaught || crash > 0f) return
        if (bigAir) {
            if (spin <= 0f) spin = SPIN_SECONDS
        } else {
            heading = (heading + side).coerceIn(-SIDEWAYS, SIDEWAYS)
        }
    }

    /** Hops from the snow; in the air it spends a boost instead. */
    fun jump() {
        if (isCaught || crash > 0f) return
        if (!inAir) {
            climb = HOP
        } else if (boosts > 0 && boost <= 0f) {
            boosts--
            boost = BOOST_SECONDS
            speed = maxOf(speed, BOOST_SPEED)
            if (abs(heading) == SIDEWAYS) heading = 0
        }
    }

    fun step(dt: Float, left: Boolean, right: Boolean, tuck: Boolean, brake: Boolean) {
        if (isCaught) {
            caught += dt
            return
        }
        pop -= dt
        safe -= dt
        boost -= dt
        if (crash > 0f) {
            crash -= dt
            if (crash <= 0f) {
                safe = SAFE_SECONDS
                heading = 0
            }
        } else {
            turnWait -= dt
            if (left != right && turnWait <= 0f && !bigAir) {
                turn(if (left) -1 else 1)
                turnWait = TURN_REPEAT
            }
            ski(dt, tuck, brake)
        }
        chase(dt)
    }

    private fun ski(dt: Float, tuck: Boolean, brake: Boolean) {
        val steps = abs(heading)
        if (!inAir) {
            val target = when {
                boost > 0f -> BOOST_SPEED
                steps == SIDEWAYS -> 0f
                brake -> BRAKE_SPEED
                tuck -> TUCK_SPEED * SPEED[steps] / SPEED[0]
                else -> SPEED[steps]
            }
            val change = (if (target < speed) 260f else 130f) * dt
            speed += (target - speed).coerceIn(-change, change)
        }
        val before = y
        x += speed * ACROSS[steps] * (if (heading < 0) -1 else 1) * dt
        y += speed * DOWNHILL[steps] * dt
        fly(dt)
        hit(before)
    }

    private fun fly(dt: Float) {
        if (!inAir) return
        if (spin > 0f) {
            spin -= dt
            if (spin <= 0f) tricks++
        }
        z += climb * dt
        climb -= GRAVITY * dt
        if (z > 0f) return
        z = 0f
        climb = 0f
        bigAir = false
        val unfinished = spin > 0f
        spin = 0f
        if (unfinished) {
            wipeOut()
        } else if (tricks > 0) {
            win(TRICK_POINTS * tricks * tricks)
            boosts = minOf(MAX_BOOSTS, boosts + 1)
        }
        tricks = 0
    }

    private fun hit(before: Float) {
        val cx = floor(x / CELL).toInt()
        val cy = floor(y / CELL).toInt()
        for (j in cy - 1..cy + 1) for (i in cx - 1..cx + 1) {
            val thing = thingAt(i, j)
            if (thing == Thing.NONE) continue
            val dx = abs(x - thingX(i, j))
            val at = thingY(i, j)
            val near = abs(y - at) < 6f
            val crossed = before < at && y >= at
            when (thing) {
                Thing.TREE -> if (near && dx < 11f && z < 30f) wipeOut()
                Thing.ROCK -> if (near && dx < 14f && z < 9f) wipeOut()
                Thing.MOGUL -> if (crossed && dx < 16f && !inAir) {
                    climb = MOGUL_HOP
                    speed *= 0.85f
                }
                Thing.RAMP -> if (crossed && dx < 19f && !inAir) {
                    climb = RAMP_JUMP
                    bigAir = true
                }
                Thing.GATE -> if (crossed && dx < GATE_HALF) {
                    win(GATE_POINTS)
                    if (++gates % 3 == 0) boosts = minOf(MAX_BOOSTS, boosts + 1)
                }
                Thing.NONE -> Unit
            }
        }
    }

    private fun win(points: Int) {
        bonus += points
        popPoints = points
        pop = 1.2f
    }

    private fun wipeOut() {
        if (safe > 0f || crash > 0f) return
        crash = CRASH_SECONDS
        speed = 0f
        boost = 0f
        z = 0f
        climb = 0f
        spin = 0f
        tricks = 0
        bigAir = false
    }

    private fun chase(dt: Float) {
        if (!chased) {
            if (metres < YETI_METRES) return
            chased = true
            yetiX = x - 90
            yetiY = y - 240
        }
        yetiSpeed += YETI_GAIN * dt
        val gap = yetiGap
        val move = maxOf(yetiSpeed * dt, gap - YETI_FAR)
        if (gap <= move + 12f && z < 25f) {
            caught = 0f
            return
        }
        if (gap < 1f) return
        yetiX += (x - yetiX) / gap * minOf(move, gap)
        yetiY += (y - yetiY) / gap * minOf(move, gap)
    }

    fun save() = listOf(
        seed, x, y, speed, heading, bonus, boosts, gates, if (chased) 1 else 0, yetiX, yetiY, yetiSpeed,
    ).joinToString(" ")

    companion object {
        /** A run saved in mid-air continues on the snow, briefly safe. Null if the text is damaged. */
        fun load(text: String): Run? {
            val v = text.split(" ").mapNotNull { it.toFloatOrNull() }
            val seed = text.substringBefore(" ").toIntOrNull()
            if (v.size != 12 || seed == null || v.any { !it.isFinite() }) return null
            return Run(seed).apply {
                x = v[1]
                y = v[2]
                speed = v[3]
                heading = v[4].toInt().coerceIn(-SIDEWAYS, SIDEWAYS)
                bonus = v[5].toInt()
                boosts = v[6].toInt().coerceIn(0, MAX_BOOSTS)
                gates = v[7].toInt()
                chased = v[8] == 1f
                yetiX = v[9]
                yetiY = v[10]
                yetiSpeed = v[11]
                safe = SAFE_SECONDS
            }
        }
    }
}
