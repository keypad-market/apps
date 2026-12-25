package io.github.djmcc34.risingtower

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** The tower wraps around at this width. All units are drawing pixels and seconds; y grows upward. */
const val WIDE = 240f
const val PER_METRE = 10f

const val GRAVITY = 700f
const val HOP = 330f
private const val SPRING_HOP = 540f
private const val RUN_SPEED = 165f
private const val RUN_PUSH = 1100f
private const val CRUMBLE_SECONDS = 0.35f
private const val REFORM_SECONDS = 2.5f
private const val SWAY = 34f
private const val FLOOR_START = -150f
private const val FLOOR_BEHIND = 300f
const val SLOW_SECONDS = 7f
const val ITEM_ABOVE = 22f
const val FOOT = 6f

/** Rows kept at once: enough for everything between the rising floor and the top of the screen. */
const val KEPT = 32

enum class Kind { SOLID, CRUMBLING, MOVING, SPRING }

enum class Item { NONE, SLOW, DOUBLE }

/** Shortest signed way from [from] to [to] around the tower. */
fun around(from: Float, to: Float): Float {
    val d = (to - from).mod(WIDE)
    return if (d > WIDE / 2) d - WIDE else d
}

/** One climb. Platform rows live in a ring, so row n is at index n % KEPT until it is reused. */
class Tower(private val random: Random = Random.Default) {
    var x = WIDE / 2
    var y = 0f
    var climb = 0f
    var push = 0f
    var facing = 1
    var top = 0f
    var bonus = 0
    var item = Item.NONE
    var floor = FLOOR_START
    var slow = 0f
    var clock = 0f
    var over = false
        private set

    /** Highest row landed on. */
    var row = 0

    /** Rows made so far. */
    var rows = 0
    val rowX = FloatArray(KEPT)
    val rowY = FloatArray(KEPT)
    val rowWidth = FloatArray(KEPT)
    val rowKind = Array(KEPT) { Kind.SOLID }
    val rowItem = Array(KEPT) { Item.NONE }

    /** Above 0 while breaking, below 0 while gone, counting toward 0. */
    val rowCrumble = FloatArray(KEPT)

    val metres get() = (top / PER_METRE).toInt()
    val points get() = metres + bonus

    val floorSpeed: Float
        get() {
            val speed = minOf(78f, 20f + top / 260f)
            return if (slow > 0f) speed * 0.25f else speed
        }

    init {
        rowX[0] = WIDE / 2
        rowWidth[0] = WIDE
        rows = 1
        build()
    }

    /** Current center of ring slot [i], including the sway of moving platforms. */
    fun platformX(i: Int): Float =
        if (rowKind[i] == Kind.MOVING) (rowX[i] + SWAY * sin(clock * 1.5f + rowY[i])).mod(WIDE) else rowX[i]

    fun isThere(i: Int) = rowCrumble[i] >= 0f

    /** Adds rows until they reach well above the screen. Each one is in reach of the row below it. */
    private fun build() {
        while (rowY[(rows - 1) % KEPT] < y + 380f) {
            val below = (rows - 1) % KEPT
            val i = rows % KEPT
            val hard = minOf(1f, rowY[below] / 9000f)
            val gap = 34f + hard * 10 + random.nextFloat() * (12f + hard * 8)
            val roll = random.nextFloat()
            val kind = when {
                rows < 6 -> Kind.SOLID
                roll < 0.08f -> Kind.SPRING
                roll < 0.16f + hard * 0.16f -> Kind.CRUMBLING
                roll < 0.24f + hard * 0.38f -> Kind.MOVING
                else -> Kind.SOLID
            }
            val swayRoom = (if (kind == Kind.MOVING) SWAY else 0f) + (if (rowKind[below] == Kind.MOVING) SWAY else 0f)
            val reach = reach(gap) - swayRoom
            rowX[i] = (rowX[below] + (random.nextFloat() * 2 - 1) * reach).mod(WIDE)
            rowY[i] = rowY[below] + gap
            rowWidth[i] = 48f - hard * 14
            rowKind[i] = kind
            rowCrumble[i] = 0f
            rowItem[i] = when {
                rows < 8 || rows % 9 != 0 -> Item.NONE
                random.nextBoolean() -> Item.SLOW
                else -> Item.DOUBLE
            }
            rows++
        }
    }

    fun useItem() {
        when (item) {
            Item.SLOW -> slow = SLOW_SECONDS
            Item.DOUBLE -> climb = HOP * 1.15f
            Item.NONE -> return
        }
        item = Item.NONE
    }

    fun step(dt: Float, left: Boolean, right: Boolean) {
        if (over) return
        clock += dt
        slow = maxOf(0f, slow - dt)
        val target = if (left == right) 0f else if (left) -RUN_SPEED else RUN_SPEED
        if (target != 0f) facing = if (left) -1 else 1
        push += (target - push).coerceIn(-RUN_PUSH * dt, RUN_PUSH * dt)
        x = (x + push * dt).mod(WIDE)

        val before = y
        climb -= GRAVITY * dt
        y += climb * dt
        crumble(dt)
        if (climb < 0f) land(before)
        collect()
        if (y > top) top = y
        build()

        floor = maxOf(floor + floorSpeed * dt, y - FLOOR_BEHIND)
        if (y <= floor) over = true
    }

    private fun crumble(dt: Float) {
        for (i in 0 until KEPT) {
            if (rowCrumble[i] > 0f) {
                rowCrumble[i] -= dt
                if (rowCrumble[i] <= 0f) rowCrumble[i] = -REFORM_SECONDS
            } else if (rowCrumble[i] < 0f) {
                rowCrumble[i] = minOf(0f, rowCrumble[i] + dt)
            }
        }
    }

    private fun land(before: Float) {
        for (n in maxOf(0, rows - KEPT) until rows) {
            val i = n % KEPT
            if (before < rowY[i] || y > rowY[i] || !isThere(i)) continue
            if (abs(around(x, platformX(i))) > rowWidth[i] / 2 + FOOT) continue
            y = rowY[i]
            climb = if (rowKind[i] == Kind.SPRING) SPRING_HOP else HOP
            if (rowKind[i] == Kind.CRUMBLING && rowCrumble[i] == 0f) rowCrumble[i] = CRUMBLE_SECONDS
            if (n > row) {
                // Skipping rows is worth more than climbing one by one.
                bonus += (n - row - 1) * 5
                row = n
            }
            return
        }
    }

    private fun collect() {
        for (i in 0 until KEPT) {
            if (rowItem[i] == Item.NONE) continue
            if (hypot(around(x, platformX(i)), y + 10 - rowY[i] - ITEM_ABOVE) > 20f) continue
            item = rowItem[i]
            rowItem[i] = Item.NONE
            bonus += 10
        }
    }

    fun save(): String {
        val state = listOf(x, y, climb, push, facing, top, bonus, item.ordinal, floor, slow, clock, row, rows)
        val ring = (0 until KEPT).map {
            listOf(rowX[it], rowY[it], rowWidth[it], rowKind[it].ordinal, rowItem[it].ordinal, rowCrumble[it])
        }
        return (state + ring.flatten()).joinToString(" ")
    }

    companion object {
        /** Farthest a hop can carry the climber sideways onto a platform [up] above, with room to spare. */
        fun reach(up: Float): Float {
            val seconds = (HOP + kotlin.math.sqrt(HOP * HOP - 2 * GRAVITY * up)) / GRAVITY
            return minOf(WIDE / 2, RUN_SPEED * (seconds - 0.2f))
        }

        /** Null if the text is damaged. */
        fun load(text: String): Tower? {
            val v = text.split(" ").mapNotNull { it.toFloatOrNull() }
            if (v.size != 13 + KEPT * 6 || v.any { !it.isFinite() }) return null
            val kinds = Kind.entries
            val items = Item.entries
            return Tower().apply {
                x = v[0]
                y = v[1]
                climb = v[2]
                push = v[3]
                facing = v[4].toInt()
                top = v[5]
                bonus = v[6].toInt()
                item = items.getOrElse(v[7].toInt()) { Item.NONE }
                floor = v[8]
                slow = v[9]
                clock = v[10]
                row = v[11].toInt()
                rows = maxOf(1, v[12].toInt())
                for (i in 0 until KEPT) {
                    val at = 13 + i * 6
                    rowX[i] = v[at]
                    rowY[i] = v[at + 1]
                    rowWidth[i] = v[at + 2]
                    rowKind[i] = kinds.getOrElse(v[at + 3].toInt()) { Kind.SOLID }
                    rowItem[i] = items.getOrElse(v[at + 4].toInt()) { Item.NONE }
                    rowCrumble[i] = v[at + 5]
                }
            }
        }
    }
}
