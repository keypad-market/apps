package io.github.djmcc34.reversi

/**
 * A position as two bitboards, bit 0 at the top left: the side to move and the other side.
 * Bitboards keep the computer player fast enough on the phone.
 */
class Board(val own: Long, val other: Long) {
    /** Every empty cell where the side to move flips something. */
    fun moves(): Long = moves(own, other)

    /** Null if the move isn't legal. The result is seen from the other side, without looking for a pass. */
    fun play(cell: Int): Board? {
        val flipped = if ((own or other) ushr cell and 1L != 0L) 0L else flips(own, other, cell)
        return if (flipped == 0L) null else Board(other xor flipped, own or flipped or (1L shl cell))
    }

    fun swapped() = Board(other, own)

    companion object {
        val START = Board((1L shl 28) or (1L shl 35), (1L shl 27) or (1L shl 36))

        private const val NOT_LEFT = 0x7F7F7F7F7F7F7F7FL // no right column, so a shift right can't wrap
        private const val NOT_RIGHT = -0x101010101010102L // no left column
        private val SHIFTS = intArrayOf(1, 7, 8, 9, -1, -7, -8, -9)
        private val MASKS = longArrayOf(
            NOT_LEFT, NOT_RIGHT, -1L, NOT_LEFT, NOT_RIGHT, NOT_LEFT, -1L, NOT_RIGHT,
        )

        /** Moves every disc one step in direction [d], dropping those that leave the board. */
        private fun step(discs: Long, d: Int): Long {
            val from = discs and MASKS[d]
            val shift = SHIFTS[d]
            return if (shift > 0) from shl shift else from ushr -shift
        }

        fun moves(own: Long, other: Long): Long {
            val empty = (own or other).inv()
            var moves = 0L
            for (d in 0..7) {
                var line = step(own, d) and other
                for (i in 0..4) line = line or (step(line, d) and other)
                moves = moves or (step(line, d) and empty)
            }
            return moves
        }

        fun flips(own: Long, other: Long, cell: Int): Long {
            var flipped = 0L
            for (d in 0..7) {
                var line = 0L
                var at = step(1L shl cell, d)
                while (at and other != 0L) {
                    line = line or at
                    at = step(at, d)
                }
                if (at and own != 0L) flipped = flipped or line
            }
            return flipped
        }
    }
}
