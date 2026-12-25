package io.github.djmcc34.sudoku

/** One puzzle in progress. Plain Kotlin, so it can be unit tested. */
class Game(val puzzle: Puzzle) {
    val values = puzzle.givens.clone()
    /** Pencil marks per cell; bit 0 is digit 1. */
    val notes = IntArray(81)
    /** Entries that the last check found wrong and that have not changed since. */
    val wrong = BooleanArray(81)
    var cursor = 40
        private set
    var pencil = false
    var elapsedMs = 0L
        private set

    /** Each entry packs the cell with its previous value and notes. */
    private val history = ArrayList<Int>()

    val solved get() = values.contentEquals(puzzle.solution)
    val full get() = values.none { it == 0 }
    val hasProgress get() = history.isNotEmpty() && !solved

    fun isGiven(i: Int) = puzzle.givens[i] != 0

    fun move(dRow: Int, dCol: Int) {
        cursor = (cursor / 9 + dRow + 9) % 9 * 9 + (cursor % 9 + dCol + 9) % 9
    }

    fun enter(digit: Int) {
        if (!pencil) set(digit, 0)
        else if (values[cursor] == 0) set(0, notes[cursor] xor (1 shl (digit - 1)))
    }

    fun erase() = set(0, 0)

    private fun set(value: Int, marks: Int) {
        val i = cursor
        if (isGiven(i) || solved || values[i] == value && notes[i] == marks) return
        history += (notes[i] shl 11) or (values[i] shl 7) or i
        values[i] = value
        notes[i] = marks
        wrong[i] = false
    }

    fun undo() {
        if (solved || history.isEmpty()) return
        val last = history.removeAt(history.lastIndex)
        cursor = last and 0x7F
        values[cursor] = last shr 7 and 0xF
        notes[cursor] = last shr 11
        wrong[cursor] = false
    }

    /** Marks wrong entries and returns how many there are. */
    fun check(): Int {
        for (i in 0 until 81) wrong[i] = values[i] != 0 && values[i] != puzzle.solution[i]
        return wrong.count { it }
    }

    fun addTime(ms: Long) {
        if (!solved) elapsedMs += ms
    }

    fun save() = listOf(
        puzzle.level.name,
        puzzle.givens.joinToString(""),
        puzzle.solution.joinToString(""),
        values.joinToString(""),
        notes.joinToString(","),
        wrong.joinToString("") { if (it) "1" else "0" },
        history.joinToString(","),
        cursor, pencil, elapsedMs,
    ).joinToString(";")

    companion object {
        /** Null if the text is not a valid save. */
        fun load(saved: String): Game? = runCatching {
            val f = saved.split(";")
            fun digits(s: String) = IntArray(81) { s[it].digitToInt() }
            fun numbers(s: String) = s.split(",").filter { it.isNotEmpty() }.map { it.toInt() }
            Game(Puzzle(Level.valueOf(f[0]), digits(f[1]), digits(f[2]))).apply {
                digits(f[3]).copyInto(values)
                numbers(f[4]).also { require(it.size == 81) }.toIntArray().copyInto(notes)
                digits(f[5]).forEachIndexed { i, w -> wrong[i] = w == 1 }
                history += numbers(f[6])
                cursor = f[7].toInt().also { require(it in 0..80) }
                pencil = f[8].toBooleanStrict()
                elapsedMs = f[9].toLong()
            }
        }.getOrNull()
    }
}
