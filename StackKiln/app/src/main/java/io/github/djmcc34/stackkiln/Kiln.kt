package io.github.djmcc34.stackkiln

import kotlin.math.pow
import kotlin.random.Random

const val COLUMNS = 7
const val VISIBLE_ROWS = 12

/** Pieces enter through two rows above the well; the game ends if anything stays there. */
const val HIDDEN_ROWS = 2
const val ROWS = VISIBLE_ROWS + HIDDEN_ROWS
const val EMPTY = 0
const val GLAZES = 4
const val KILN = 5
const val MATCH = 4
const val FIRE_SECONDS = 0.4f
const val SETTLE_SECONDS = 0.16f
private const val LOCK_SECONDS = 0.4f
private const val SOFT_DROP_SECONDS = 0.045f

/** Blocks as offsets from the first one, which rotation turns around. */
private val SHAPES = listOf(
    intArrayOf(0, 0),
    intArrayOf(0, 0, 0, -1),
    intArrayOf(0, 0, 0, -1, 1, 0),
    intArrayOf(0, 0, -1, 0, 1, 0),
)

/** Block glazes plus which of the [SHAPES] they form. */
class Piece(val shape: Int, val blocks: IntArray) {
    val size get() = blocks.size
    fun dx(i: Int) = SHAPES[shape][i * 2]
    fun dy(i: Int) = SHAPES[shape][i * 2 + 1]
}

enum class Phase { FALLING, FIRING, SETTLING, OVER }

/** The whole game. Rows count down from the top; the caller advances time with [step]. */
class Kiln(private val random: Random = Random.Default) {
    val grid = IntArray(COLUMNS * ROWS)
    val firing = BooleanArray(grid.size)
    var phase = Phase.FALLING
        private set
    var timer = 0f
        private set
    var piece = deal()
    var next = deal()
    var held: Piece? = null
    var column = 0
    var row = 0
    var turns = 0
    private var swapped = false
    var score = 0
    var chain = 0
        private set
    var bestChain = 0
    private var fall = 0f
    private var lock = 0f

    private val group = IntArray(grid.size)
    private val seen = BooleanArray(grid.size)

    val level get() = 1 + score / 400
    val fallSeconds get() = maxOf(0.1f, 0.8f * 0.88f.pow(level - 1))

    init {
        enter()
    }

    private fun deal(): Piece {
        if (random.nextInt(18) == 0) return Piece(0, intArrayOf(KILN))
        val shape = 1 + random.nextInt(SHAPES.size - 1)
        return Piece(shape, IntArray(SHAPES[shape].size / 2) { 1 + random.nextInt(GLAZES) })
    }

    /** Column of block [i] when the piece is turned [turns] quarter turns. */
    fun blockColumn(i: Int, turns: Int = this.turns) = column + when (turns) {
        0 -> piece.dx(i)
        1 -> -piece.dy(i)
        2 -> -piece.dx(i)
        else -> piece.dy(i)
    }

    fun blockRow(i: Int, turns: Int = this.turns) = row + when (turns) {
        0 -> piece.dy(i)
        1 -> piece.dx(i)
        2 -> -piece.dy(i)
        else -> -piece.dx(i)
    }

    private fun fits(): Boolean {
        for (i in 0 until piece.size) {
            val c = blockColumn(i)
            val r = blockRow(i)
            if (c !in 0 until COLUMNS || r !in 0 until ROWS || grid[r * COLUMNS + c] != EMPTY) return false
        }
        return true
    }

    private fun enter() {
        column = COLUMNS / 2
        row = HIDDEN_ROWS - 1
        turns = 0
        fall = 0f
        lock = 0f
        phase = if (fits()) Phase.FALLING else Phase.OVER
    }

    private fun shift(columns: Int, rows: Int): Boolean {
        column += columns
        row += rows
        if (fits()) return true
        column -= columns
        row -= rows
        return false
    }

    fun move(side: Int) {
        if (phase == Phase.FALLING && shift(side, 0)) lock = 0f
    }

    /** A quarter turn clockwise, nudged off walls and neighbors if needed. */
    fun rotate() {
        if (phase != Phase.FALLING || piece.size == 1) return
        val before = turns
        turns = (turns + 1) % 4
        if (fits() || shift(-1, 0) || shift(1, 0) || shift(0, -1)) {
            lock = 0f
        } else {
            turns = before
        }
    }

    fun drop() {
        if (phase != Phase.FALLING) return
        while (shift(0, 1)) score++
        land()
    }

    /** Swaps with the held piece, once per piece dropped. */
    fun swap() {
        if (phase != Phase.FALLING || swapped) return
        val out = held
        held = piece
        if (out == null) {
            piece = next
            next = deal()
        } else {
            piece = out
        }
        swapped = true
        enter()
    }

    /** Row the first block would land on, for the drop guide. */
    fun landingRow(): Int {
        val before = row
        while (shift(0, 1)) Unit
        val landing = row
        row = before
        return landing
    }

    fun step(dt: Float, fast: Boolean) {
        when (phase) {
            Phase.FALLING -> {
                fall += dt
                val wait = if (fast) minOf(SOFT_DROP_SECONDS, fallSeconds) else fallSeconds
                if (shift(0, 1)) {
                    row--
                    lock = 0f
                    if (fall >= wait) {
                        fall = 0f
                        row++
                    }
                } else {
                    lock += dt
                    if (lock >= LOCK_SECONDS || fast && lock >= SOFT_DROP_SECONDS * 3) land()
                }
            }
            Phase.FIRING -> {
                timer -= dt
                if (timer <= 0f) {
                    for (i in grid.indices) if (firing[i]) grid[i] = EMPTY
                    firing.fill(false)
                    settle()
                    phase = Phase.SETTLING
                    timer = SETTLE_SECONDS
                }
            }
            Phase.SETTLING -> {
                timer -= dt
                if (timer <= 0f) fireOrContinue()
            }
            Phase.OVER -> Unit
        }
    }

    private fun land() {
        chain = 0
        if (piece.blocks[0] == KILN) {
            fireKiln()
            return
        }
        for (i in 0 until piece.size) grid[blockRow(i) * COLUMNS + blockColumn(i)] = piece.blocks[i]
        settle()
        phase = Phase.SETTLING
        timer = SETTLE_SECONDS
    }

    /** The kiln block clears every block of the glaze it lands on; on the bare floor it just burns out. */
    private fun fireKiln() {
        val at = row * COLUMNS + column
        val glaze = if (row + 1 < ROWS) grid[at + COLUMNS] else EMPTY
        grid[at] = KILN
        firing[at] = true
        var count = 0
        if (glaze != EMPTY) for (i in grid.indices) if (grid[i] == glaze) {
            firing[i] = true
            count++
        }
        fire(count)
    }

    private fun fire(count: Int) {
        chain++
        bestChain = maxOf(bestChain, chain)
        // Each link of a chain doubles what the blocks are worth.
        score += count * 10 * (1 shl minOf(chain - 1, 6))
        phase = Phase.FIRING
        timer = FIRE_SECONDS
    }

    private fun fireOrContinue() {
        val count = findMatches()
        if (count > 0) return fire(count)
        for (i in 0 until HIDDEN_ROWS * COLUMNS) if (grid[i] != EMPTY) {
            phase = Phase.OVER
            return
        }
        piece = next
        next = deal()
        swapped = false
        enter()
    }

    /** Every block falls as far as it can. */
    fun settle() {
        for (c in 0 until COLUMNS) {
            var to = ROWS - 1
            for (r in ROWS - 1 downTo 0) {
                val block = grid[r * COLUMNS + c]
                if (block == EMPTY) continue
                grid[r * COLUMNS + c] = EMPTY
                grid[to-- * COLUMNS + c] = block
            }
        }
    }

    /** Marks joined groups of [MATCH] or more in [firing] and returns how many blocks they hold. */
    fun findMatches(): Int {
        seen.fill(false)
        var total = 0
        for (start in grid.indices) {
            if (grid[start] == EMPTY || seen[start]) continue
            var size = 0
            var next = 0
            group[size++] = start
            seen[start] = true
            while (next < size) {
                val at = group[next++]
                val c = at % COLUMNS
                for (side in 0 until 4) {
                    val near = when (side) {
                        0 -> if (c > 0) at - 1 else continue
                        1 -> if (c < COLUMNS - 1) at + 1 else continue
                        2 -> at - COLUMNS
                        else -> at + COLUMNS
                    }
                    if (near !in grid.indices || seen[near] || grid[near] != grid[start]) continue
                    seen[near] = true
                    group[size++] = near
                }
            }
            if (size < MATCH) continue
            for (i in 0 until size) firing[group[i]] = true
            total += size
        }
        return total
    }

    /** Mid-fire games are saved as if the fire had not started yet, so they pick up from the same blocks. */
    fun save(): String {
        fun text(p: Piece?) = if (p == null) "-" else "${p.shape}" + p.blocks.joinToString("")
        return listOf(
            grid.joinToString(""), text(piece), text(next), text(held), column, row, turns, score, bestChain,
            if (swapped) 1 else 0, if (phase == Phase.FALLING) 1 else 0,
        ).joinToString(" ")
    }

    companion object {
        /** Null if the text is damaged. */
        fun load(text: String, random: Random = Random.Default): Kiln? = try {
            val v = text.split(" ")
            fun piece(s: String): Piece {
                val shape = s[0].digitToInt()
                val blocks = IntArray(s.length - 1) { s[it + 1].digitToInt() }
                require(blocks.size == SHAPES[shape].size / 2 && blocks.all { it in 1..KILN })
                return Piece(shape, blocks)
            }
            Kiln(random).apply {
                require(v.size == 11 && v[0].length == grid.size)
                for (i in grid.indices) grid[i] = v[0][i].digitToInt().also { require(it in EMPTY..KILN) }
                piece = piece(v[1])
                next = piece(v[2])
                held = if (v[3] == "-") null else piece(v[3])
                column = v[4].toInt()
                row = v[5].toInt()
                turns = v[6].toInt().also { require(it in 0..3) }
                score = v[7].toInt()
                bestChain = v[8].toInt()
                swapped = v[9] == "1"
                if (v[10] == "1") {
                    require(fits())
                } else {
                    // The piece had already landed: carry on with the blocks it left.
                    for (i in grid.indices) if (grid[i] == KILN) grid[i] = EMPTY
                    settle()
                    phase = Phase.SETTLING
                    timer = SETTLE_SECONDS
                }
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }
}
