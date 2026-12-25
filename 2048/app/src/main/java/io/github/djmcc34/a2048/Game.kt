package io.github.djmcc34.a2048

import kotlin.random.Random

const val SIZE = 4
private const val WIN = 2048

enum class Direction {
    LEFT, RIGHT, UP, DOWN;

    /** Board index of the [k]th cell of a line, counted from the wall the tiles slide towards. */
    fun cell(line: Int, k: Int) = when (this) {
        LEFT -> line * SIZE + k
        RIGHT -> line * SIZE + SIZE - 1 - k
        UP -> k * SIZE + line
        DOWN -> (SIZE - 1 - k) * SIZE + line
    }
}

/** One tile's travel in a move, for the animation. [value] is from before any merge. */
class Slide(val from: Int, val to: Int, val value: Int)

/** Rules and score. Plain Kotlin, so it can be unit tested. [record] is the best of earlier games. */
class Game(private val record: Int = 0, private val random: Random = Random.Default) {
    /** Tile values in reading order, 0 for empty. */
    var board = IntArray(SIZE * SIZE)
        private set
    var score = 0
        private set
    private var keepGoing = false
    private var previousBoard: IntArray? = null
    private var previousScore = 0

    /** What the last move did, for the animation. */
    var slides = emptyList<Slide>()
        private set
    var spawned = -1
        private set

    init {
        spawn()
        spawn()
    }

    /** Derived from the score, so undoing a record also takes it back. */
    val best get() = maxOf(record, score)
    private val reachedWin get() = board.any { it >= WIN }
    /** Waiting for the player to keep going or start again. */
    val won get() = reachedWin && !keepGoing
    val over get() = Direction.entries.all { slide(it).board.contentEquals(board) }
    /** Every move adds a tile or scores, so this is true from the first move. */
    val inProgress get() = !over && (score > 0 || board.count { it != 0 } > 2)

    private class Result(val board: IntArray, val gained: Int, val slides: List<Slide>)

    private fun slide(direction: Direction): Result {
        val next = IntArray(board.size)
        val slides = ArrayList<Slide>()
        var gained = 0
        for (line in 0 until SIZE) {
            var filled = 0
            var canMerge = false
            for (k in 0 until SIZE) {
                val from = direction.cell(line, k)
                val value = board[from]
                if (value == 0) continue
                if (canMerge && next[direction.cell(line, filled - 1)] == value) {
                    val to = direction.cell(line, filled - 1)
                    next[to] = value * 2
                    gained += value * 2
                    slides += Slide(from, to, value)
                    canMerge = false
                } else {
                    val to = direction.cell(line, filled++)
                    next[to] = value
                    slides += Slide(from, to, value)
                    canMerge = true
                }
            }
        }
        return Result(next, gained, slides)
    }

    /** Returns whether anything moved. */
    fun move(direction: Direction): Boolean {
        if (won) return false
        val result = slide(direction)
        if (result.board.contentEquals(board)) return false
        previousBoard = board
        previousScore = score
        board = result.board
        score += result.gained
        slides = result.slides
        spawn()
        return true
    }

    private fun spawn() {
        spawned = board.indices.filter { board[it] == 0 }.random(random)
        board[spawned] = if (random.nextInt(10) == 0) 4 else 2
    }

    /** Takes back the last move only. */
    fun undo(): Boolean {
        board = previousBoard ?: return false
        score = previousScore
        previousBoard = null
        if (!reachedWin) keepGoing = false
        return true
    }

    fun keepGoing() {
        keepGoing = true
    }

    fun save() = listOf(
        board.joinToString(","), score, record, keepGoing,
        previousBoard?.joinToString(",").orEmpty(), previousScore,
    ).joinToString(";")

    companion object {
        /** Null if the text is not a valid save. */
        fun load(saved: String, random: Random = Random.Default): Game? = runCatching {
            val f = saved.split(";")
            fun tiles(s: String) = s.split(",").map { it.toInt() }.toIntArray().also { tiles ->
                require(tiles.size == SIZE * SIZE)
                require(tiles.all { it == 0 || it >= 2 && Integer.bitCount(it) == 1 })
            }
            Game(f[2].toInt(), random).apply {
                board = tiles(f[0])
                score = f[1].toInt()
                keepGoing = f[3].toBooleanStrict()
                previousBoard = if (f[4].isEmpty()) null else tiles(f[4])
                previousScore = f[5].toInt()
            }
        }.getOrNull()
    }
}
