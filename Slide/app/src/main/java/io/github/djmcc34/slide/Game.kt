package io.github.djmcc34.slide

import kotlin.random.Random

/** One board in progress. Plain Kotlin, so it can be unit tested. [tiles] is in reading order, 0 for the gap. */
class Game(val size: Int, val tiles: IntArray) {
    var moves = 0
        private set
    var elapsedMs = 0L
        private set

    val solved get() = tiles.indices.all { inPlace(it) || tiles[it] == 0 && it == tiles.lastIndex }
    val inProgress get() = moves > 0 && !solved

    fun inPlace(i: Int) = tiles[i] == i + 1

    /** Slides the tile next to the gap by one cell in the given direction. Returns whether one could. */
    fun move(dRow: Int, dCol: Int): Boolean {
        val gap = tiles.indexOf(0)
        val row = gap / size - dRow
        val col = gap % size - dCol
        if (solved || row !in 0 until size || col !in 0 until size) return false
        val from = row * size + col
        tiles[gap] = tiles[from]
        tiles[from] = 0
        moves++
        return true
    }

    /** The clock starts with the first move. */
    fun addTime(ms: Long) {
        if (inProgress) elapsedMs += ms
    }

    fun save() = "$size;${tiles.joinToString(",")};$moves;$elapsedMs"

    companion object {
        val SIZES = 3..5

        fun new(size: Int, random: Random = Random.Default): Game {
            val tiles = IntArray(size * size) { it }
            do {
                tiles.shuffle(random)
                if (!solvable(size, tiles)) {
                    // Swapping any two tiles makes an unsolvable board solvable.
                    val (a, b) = tiles.indices.filter { tiles[it] != 0 }
                    tiles[a] = tiles[b].also { tiles[b] = tiles[a] }
                }
            } while (Game(size, tiles).solved)
            return Game(size, tiles)
        }

        /**
         * Sideways moves keep the number of out-of-order pairs. On an even width, a vertical move
         * changes its parity along with the gap's row.
         */
        fun solvable(size: Int, tiles: IntArray): Boolean {
            val order = tiles.filter { it != 0 }
            val inversions = order.indices.sumOf { i -> (i + 1 until order.size).count { order[it] < order[i] } }
            val rowsBelowGap = size - 1 - tiles.indexOf(0) / size
            return (if (size % 2 == 1) inversions else inversions + rowsBelowGap) % 2 == 0
        }

        /** Null if the text is not a valid save. */
        fun load(saved: String): Game? = runCatching {
            val f = saved.split(";")
            val size = f[0].toInt().also { require(it in SIZES) }
            val tiles = f[1].split(",").map { it.toInt() }.toIntArray()
            require(tiles.sorted() == (0 until size * size).toList() && solvable(size, tiles))
            Game(size, tiles).apply {
                moves = f[2].toInt()
                elapsedMs = f[3].toLong()
            }
        }.getOrNull()
    }
}
