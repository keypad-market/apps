package io.github.djmcc34.reversi

enum class Level { EASY, MEDIUM, HARD }

/** One game, kept as its list of moves. Plain Kotlin, so it can be unit tested. Black starts. */
class Game(var level: Level = Level.EASY, var twoPlayers: Boolean = false) {
    private val history = ArrayList<Int>()

    /** Seen from the side to move. */
    var board = Board.START
        private set
    var blackToMove = true
        private set
    /** The side that isn't to move had no legal move and was skipped. */
    var passed = false
        private set

    val over get() = board.moves() == 0L
    val inProgress get() = history.isNotEmpty() && !over
    val lastMove get() = history.lastOrNull()
    val computerToMove get() = !twoPlayers && !blackToMove && !over
    val black get() = if (blackToMove) board.own else board.other
    val white get() = if (blackToMove) board.other else board.own

    fun play(cell: Int): Boolean {
        val next = board.play(cell) ?: return false
        history += cell
        passed = next.moves() == 0L && next.swapped().moves() != 0L
        board = if (passed) next.swapped() else next
        if (!passed) blackToMove = !blackToMove
        return true
    }

    /** Against the computer, goes back to the player's own last move. */
    fun undo(): Boolean {
        val moves = ArrayList(history)
        if (moves.isEmpty()) return false
        do {
            moves.removeAt(moves.lastIndex)
            replay(moves)
        } while (computerToMove && moves.isNotEmpty())
        return true
    }

    private fun replay(moves: List<Int>) {
        history.clear()
        board = Board.START
        blackToMove = true
        passed = false
        for (move in moves) require(play(move))
    }

    fun save() = "$level;$twoPlayers;${history.joinToString(",")}"

    companion object {
        /** Null if the text is not a valid save. */
        fun load(saved: String): Game? = runCatching {
            val (level, twoPlayers, moves) = saved.split(";")
            Game(Level.valueOf(level), twoPlayers.toBooleanStrict()).apply {
                replay(moves.split(",").filter { it.isNotEmpty() }.map { it.toInt().also { cell -> require(cell in 0..63) } })
            }
        }.getOrNull()
    }
}
