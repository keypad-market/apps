package io.github.djmcc34.beathopper

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

/** Physics runs in beats, not seconds, so every tempo plays the same. */
const val TICKS_PER_BEAT = 96
private const val TICK = 1f / TICKS_PER_BEAT

/** Peak of a jump in blocks. */
private const val PEAK = 2.1f
private const val LAUNCH = 4 * PEAK
private const val GRAVITY = 8 * PEAK

/** A pad throws the cube 4.7 blocks up, for a beat and a half. */
private const val PAD = LAUNCH * 1.5f

/** Flying: how fast holding speeds the cube up, letting go pulls it down, and its top speed. */
private const val LIFT = 12f
private const val SINK = 10f
private const val FLY = 5f

const val CUBE = 0.9f

/** Where a ring hangs: half a beat into its beat, at the top of a jump. */
const val RING_X = BLOCKS_PER_BEAT / 2f
const val RING_Y = PEAK + CUBE / 2

/** How far off a ring a press still counts; about a fifth of a beat either way. */
private const val RING_REACH_X = 0.9f
private const val RING_REACH_Y = 1.3f

/** Half the cube's width where it counts; a bit less than it looks, to be kind. */
private const val HALF = 0.35f
private const val SPIKE_HALF = 0.18f
private const val SPIKE_TOP = 0.55f

/** How far below a ledge the cube still gets onto it. */
private const val LEDGE = 0.3f

/**
 * The cube on its way through a level. [x] is its center and [y] its underside, in blocks above the
 * starting floor, or below the ceiling while gravity is flipped.
 */
class Hopper(val level: Level) {
    var ticks = 0
        private set
    var y = 0f
        private set
    var climb = 0f
        private set
    var grounded = true
        private set
    var dead = false
        private set
    var flipped = false
        private set

    /** World height of the ceiling the cube last fell to. */
    var ceiling = 0
        private set

    /** Degrees the cube has turned: half a turn per jump, settling on a side when it lands. */
    var turn = 0f
        private set

    var held = false
        private set

    /** Pressed in the air and still held, so the next ring in reach is used. */
    private var armed = false

    val beat get() = ticks * TICK
    val x get() = beat * BLOCKS_PER_BEAT
    val done get() = x >= level.length
    val percent get() = if (done) 100 else minOf(99, (x * 100 / level.length).toInt())
    val flying get() = level.column(floor(x).toInt()).flying

    fun startAt(beat: Int) {
        ticks = beat * TICKS_PER_BEAT
        val column = level.column(beat * BLOCKS_PER_BEAT)
        flipped = column.flipped
        ceiling = column.ceiling
        y = column.top.toFloat()
        turn = 0f
        climb = 0f
        grounded = true
        dead = false
        held = false
        armed = false
    }

    /** Copies another cube's state; used to try out different jumps. */
    fun copyFrom(other: Hopper) {
        ticks = other.ticks
        y = other.y
        climb = other.climb
        grounded = other.grounded
        dead = other.dead
        flipped = other.flipped
        ceiling = other.ceiling
        turn = other.turn
        held = other.held
        armed = other.armed
    }

    /**
     * One tick with the key down or not. On the ground that jumps, so holding it jumps again on landing;
     * flying, it rises; and a new press in the air uses a ring.
     */
    fun step(press: Boolean) {
        if (dead || done) return
        if (!press) armed = false else if (!held) armed = !grounded
        held = press
        val flying = flying
        if (grounded && press && !flying) {
            climb = LAUNCH
            grounded = false
        }
        ticks++
        if (flying) {
            climb = (climb + (if (press) LIFT else -SINK) * TICK).coerceIn(-FLY, FLY)
            y += climb * TICK
            turn = -climb * 6
        } else if (!grounded) {
            y += climb * TICK - GRAVITY * TICK * TICK / 2
            climb -= GRAVITY * TICK
            turn += 180 * TICK
        } else {
            turn += (round(turn / 90) * 90 - turn) * 0.2f
        }
        val x = x
        val center = floor(x).toInt()
        val here = level.column(center)
        if (here.flipped != flipped) {
            // Same place, seen from the other side.
            if (here.flipped) ceiling = here.ceiling
            flipped = !flipped
            y = ceiling - CUBE - y
            climb = -climb / 2
            grounded = false
        }
        // The speed check keeps a pad from firing again while the cube leaves it.
        if (here.pad && abs(y - here.top) < LEDGE && climb <= LAUNCH) {
            climb = PAD
            grounded = false
        }
        if (armed && nearRing(x)) {
            climb = LAUNCH
            armed = false
        }
        collide(x)
        if (!dead && here.ground == PIT && !here.floats && y < (if (flipped) 0 else here.base) - 1) dead = true
    }

    private fun nearRing(x: Float): Boolean {
        val n = (x / BLOCKS_PER_BEAT).toInt()
        val height = level.ring(n)
        return height != PIT && abs(x - n * BLOCKS_PER_BEAT - RING_X) < RING_REACH_X &&
            abs(y + CUBE / 2 - height - RING_Y) < RING_REACH_Y
    }

    private fun collide(x: Float) {
        var ground = PIT
        for (i in floor(x - HALF).toInt()..floor(x + HALF).toInt()) {
            val column = level.column(i, flipped)
            val onSpike = abs(x - i - 0.5f) < HALF + SPIKE_HALF
            if (column.spike && onSpike && y < column.ground + SPIKE_TOP) dead = true
            var top = column.ground
            if (column.floats) {
                if (y >= column.slab - LEDGE) {
                    top = column.slab
                    if (column.slabSpike && onSpike && y < top + SPIKE_TOP) dead = true
                } else if (y + CUBE > column.slab - SLAB) {
                    dead = true
                }
            }
            if (top > ground) ground = top
            val over = y + CUBE - column.cap
            if (over > LEDGE) {
                dead = true
            } else if (over > 0f) {
                y -= over
                climb = minOf(climb, 0f)
            }
        }
        if (ground != PIT && ground - y > LEDGE) dead = true
        if (dead) return
        if (climb <= 0f && y <= ground) {
            y = ground.toFloat()
            climb = 0f
            grounded = true
        } else if (grounded && y > ground) {
            grounded = false
            climb = 0f
        }
    }
}
