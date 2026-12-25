package io.github.djmcc34.chess

/** One game: the position, how it stands, and saving. */
class Game(fen: String = START) {
    enum class State { PLAYING, CHECKMATE, STALEMATE, REPETITION, FIFTY_MOVES, INSUFFICIENT }

    val position = Position(fen)
    var legalMoves = emptyList<Int>()
        private set
    var state = State.PLAYING
        private set

    init {
        update()
    }

    /** Plays [move] if it is legal and the game is not over. */
    fun play(move: Int): Boolean {
        if (move !in legalMoves) return false
        position.make(move)
        update()
        return true
    }

    fun undo() {
        position.unmake()
        update()
    }

    private fun update() {
        val moves = position.legalMoves()
        state = when {
            moves.isEmpty() -> if (position.inCheck) State.CHECKMATE else State.STALEMATE
            position.insufficientMaterial() -> State.INSUFFICIENT
            position.occurrences() >= 3 -> State.REPETITION
            position.halfmoves >= 100 -> State.FIFTY_MOVES
            else -> State.PLAYING
        }
        legalMoves = if (state == State.PLAYING) moves else emptyList()
    }

    fun save() = (0 until position.ply).joinToString(",") { position.moveAt(it).toString() }

    companion object {
        /** Replays a save, or returns null if it is damaged. */
        fun load(save: String): Game? {
            val game = Game()
            if (save.isEmpty()) return game
            for (move in save.split(",")) {
                if (!game.play(move.toIntOrNull() ?: return null)) return null
            }
            return game
        }
    }
}
