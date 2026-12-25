package io.github.djmcc34.minesweeper

import kotlin.random.Random

const val ROWS = 12
const val COLS = 12
const val MINES = 22

/** Minesweeper rules and state. No Android dependencies. Cells are indexed row * cols + col. */
class Game(
    val rows: Int = ROWS,
    val cols: Int = COLS,
    val mines: Int = MINES,
    private val random: Random = Random.Default,
) {
    enum class State { NEW, PLAYING, WON, LOST }

    init {
        require(mines in 1..rows * cols - 9) { "The first reveal needs 9 mine-free cells" }
    }

    private val mine = BooleanArray(rows * cols)
    private val revealed = BooleanArray(rows * cols)
    private val flagged = BooleanArray(rows * cols)

    var state = State.NEW
        private set
    var elapsedMs = 0L
        private set
    var cursor = rows / 2 * cols + cols / 2
        private set

    val minesLeft get() = mines - flagged.count { it }

    fun isMine(i: Int) = mine[i]
    fun isRevealed(i: Int) = revealed[i]
    fun isFlagged(i: Int) = flagged[i]
    fun number(i: Int) = neighbors(i).count { mine[it] }

    fun neighbors(i: Int): List<Int> {
        val r = i / cols
        val c = i % cols
        return (r - 1..r + 1).flatMap { nr -> (c - 1..c + 1).map { nc -> nr to nc } }
            .filter { (nr, nc) -> nr in 0 until rows && nc in 0 until cols && (nr != r || nc != c) }
            .map { (nr, nc) -> nr * cols + nc }
    }

    fun move(dRow: Int, dCol: Int) {
        cursor = (cursor / cols + dRow).mod(rows) * cols + (cursor % cols + dCol).mod(cols)
    }

    /** Opens the cell, or the neighbors of an already open number whose flags match. */
    fun reveal(i: Int = cursor) {
        if (state == State.WON || state == State.LOST || flagged[i]) return
        if (state == State.NEW) {
            val safe = neighbors(i) + i
            (mine.indices - safe.toSet()).shuffled(random).take(mines).forEach { mine[it] = true }
            state = State.PLAYING
        }
        if (!revealed[i]) {
            open(i)
        } else if (neighbors(i).count { flagged[it] } == number(i)) {
            neighbors(i).forEach(::open)
        }
        if (mine.indices.any { mine[it] && revealed[it] }) {
            state = State.LOST
        } else if (mine.indices.all { mine[it] || revealed[it] }) {
            state = State.WON
        }
    }

    private fun open(start: Int) {
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            if (revealed[i] || flagged[i]) continue
            revealed[i] = true
            if (!mine[i] && number(i) == 0) queue += neighbors(i)
        }
    }

    fun toggleFlag(i: Int = cursor) {
        if (state == State.WON || state == State.LOST || revealed[i]) return
        flagged[i] = !flagged[i]
    }

    fun addTime(ms: Long) {
        if (state == State.PLAYING) elapsedMs += ms
    }

    /** "state;elapsedMs;cursor;cells", one digit per cell: 1 mine + 2 revealed + 4 flagged. */
    fun save(): String {
        val cells = mine.indices.joinToString("") {
            ((if (mine[it]) 1 else 0) + (if (revealed[it]) 2 else 0) + (if (flagged[it]) 4 else 0)).toString()
        }
        return "$state;$elapsedMs;$cursor;$cells"
    }

    companion object {
        /** Returns null if the text is not a valid save for this board. */
        fun load(text: String, rows: Int = ROWS, cols: Int = COLS, mines: Int = MINES): Game? {
            val parts = text.split(";")
            if (parts.size != 4) return null
            val game = Game(rows, cols, mines)
            game.state = State.entries.find { it.name == parts[0] } ?: return null
            game.elapsedMs = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            game.cursor = parts[2].toIntOrNull()?.takeIf { it in game.mine.indices } ?: return null
            val cells = parts[3]
            if (cells.length != rows * cols || cells.any { it !in '0'..'7' }) return null
            cells.forEachIndexed { i, ch ->
                val bits = ch - '0'
                game.mine[i] = bits and 1 != 0
                game.revealed[i] = bits and 2 != 0
                game.flagged[i] = bits and 4 != 0
            }
            val expectedMines = if (game.state == State.NEW) 0 else mines
            return game.takeIf { it.mine.count { m -> m } == expectedMines }
        }
    }
}
