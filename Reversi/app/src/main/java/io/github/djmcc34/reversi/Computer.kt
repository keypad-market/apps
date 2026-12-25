package io.github.djmcc34.reversi

import kotlin.random.Random

private const val WIN = 10_000
private const val INFINITY = 1_000_000

/** Corners are safe for good; the cells next to them give them away. */
private val WEIGHTS = intArrayOf(
    100, -20, 10, 5, 5, 10, -20, 100,
    -20, -50, -2, -2, -2, -2, -50, -20,
    10, -2, 3, 1, 1, 3, -2, 10,
    5, -2, 1, 0, 0, 1, -2, 5,
    5, -2, 1, 0, 0, 1, -2, 5,
    10, -2, 3, 1, 1, 3, -2, 10,
    -20, -50, -2, -2, -2, -2, -50, -20,
    100, -20, 10, 5, 5, 10, -20, 100,
)
/** Best cells first, so more of the search can be skipped. */
private val ORDER = WEIGHTS.indices.sortedByDescending { WEIGHTS[it] }.toIntArray()

private class OutOfTime : RuntimeException() {
    override fun fillInStackTrace() = this
}

/** Picks a move for the side to move. Slow, so call it off the UI thread. */
class Computer(private val level: Level, private val random: Random = Random.Default, private val limitMs: Long = 1200) {
    private var deadline = 0L
    private var nodes = 0

    fun choose(board: Board): Int {
        val moves = ORDER.filter { board.moves() ushr it and 1L != 0L }
        return when (level) {
            // Grabbing the most discs is the classic beginner's mistake.
            Level.EASY -> moves.shuffled(random).maxBy { -score(board.play(it)!!, true) }
            Level.MEDIUM -> search(board, moves.shuffled(random), 2, INFINITY)!!
            Level.HARD -> deepen(board, moves)
        }
    }

    private fun deepen(board: Board, moves: List<Int>): Int {
        deadline = System.nanoTime() + limitMs * 1_000_000
        var best = moves.first()
        val empty = java.lang.Long.bitCount((board.own or board.other).inv())
        for (depth in 2..empty) {
            // The last best move goes first.
            best = search(board, listOf(best) + (moves - best), depth, INFINITY) ?: break
        }
        return best
    }

    /** Null if time ran out. */
    private fun search(board: Board, moves: List<Int>, depth: Int, limit: Int): Int? {
        if (level != Level.HARD) deadline = Long.MAX_VALUE
        var best = moves.first()
        var alpha = -limit
        try {
            for (move in moves) {
                val next = board.play(move)!!
                val value = -value(next.own, next.other, depth - 1, -limit, -alpha)
                if (value > alpha) {
                    alpha = value
                    best = move
                }
            }
        } catch (_: OutOfTime) {
            return null
        }
        return best
    }

    /** Alpha-beta search, seen from the side to move. */
    private fun value(own: Long, other: Long, depth: Int, low: Int, high: Int): Int {
        if (++nodes and 255 == 0 && deadline != Long.MAX_VALUE && System.nanoTime() - deadline > 0) throw OutOfTime()
        val moves = Board.moves(own, other)
        if (moves == 0L) {
            if (Board.moves(other, own) == 0L) return score(Board(own, other), false)
            return -value(other, own, depth, -high, -low)
        }
        if (depth <= 0) return estimate(own, other, moves)
        var alpha = low
        for (cell in ORDER) {
            if (moves ushr cell and 1L == 0L) continue
            val flipped = Board.flips(own, other, cell)
            val value = -value(other xor flipped, own or flipped or (1L shl cell), depth - 1, -high, -alpha)
            if (value >= high) return value
            if (value > alpha) alpha = value
        }
        return alpha
    }

    /** Disc difference; at the end of the game a win outweighs any estimate. */
    private fun score(board: Board, discsOnly: Boolean): Int {
        val difference = java.lang.Long.bitCount(board.own) - java.lang.Long.bitCount(board.other)
        return if (discsOnly) difference else difference + WIN * Integer.signum(difference)
    }

    private fun estimate(own: Long, other: Long, moves: Long): Int {
        var value = 5 * (java.lang.Long.bitCount(moves) - java.lang.Long.bitCount(Board.moves(other, own)))
        var discs = own or other
        while (discs != 0L) {
            val cell = java.lang.Long.numberOfTrailingZeros(discs)
            value += if (own ushr cell and 1L != 0L) WEIGHTS[cell] else -WEIGHTS[cell]
            discs = discs and (discs - 1)
        }
        return value
    }
}
