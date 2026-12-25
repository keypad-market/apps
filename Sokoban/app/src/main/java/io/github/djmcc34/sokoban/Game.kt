package io.github.djmcc34.sokoban

/** A level in the usual text format: # wall, $ box, . goal, * box on goal, @ player, + player on goal. */
class Level(val rows: List<String>) {
    val width = rows.maxOf { it.length }
    val height = rows.size
    val walls = find("#")
    val goals = find(".*+")
    val boxes = find("$*")
    val start = find("@+").single()

    /** Cells the player could ever walk on, so the outside can be drawn differently. */
    val floor: Set<Int> = HashSet<Int>().also { seen ->
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty()) {
            val cell = queue.removeFirst()
            if (cell in walls || !seen.add(cell)) continue
            queue += listOf(cell - 1, cell + 1, cell - width, cell + width)
        }
    }

    private fun find(symbols: String): Set<Int> {
        val cells = HashSet<Int>()
        rows.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c in symbols) cells += y * width + x } }
        return cells
    }
}

/** One level in progress, kept as its list of steps. Plain Kotlin, so it can be unit tested. */
class Game(val number: Int) {
    private class Step(val by: Int, val push: Boolean)

    val level = LEVELS[number]
    private val steps = ArrayList<Step>()
    /** The steps thrown away by a restart, until the next move. */
    private var restarted = emptyList<Step>()

    var player = level.start
        private set
    val boxes = HashSet(level.boxes)

    val moves get() = steps.size
    val solved get() = boxes == level.goals

    fun move(dRow: Int, dCol: Int): Boolean {
        if (solved || !walk(dRow * level.width + dCol)) return false
        restarted = emptyList()
        return true
    }

    private fun walk(by: Int): Boolean {
        val to = player + by
        val push = to in boxes
        if (to in level.walls || push && (to + by in level.walls || to + by in boxes)) return false
        if (push) {
            boxes -= to
            boxes += to + by
        }
        player = to
        steps += Step(by, push)
        return true
    }

    /** Takes back one step, or a restart that nothing followed. */
    fun undo(): Boolean {
        if (steps.isEmpty()) {
            if (restarted.isEmpty()) return false
            val again = restarted
            restarted = emptyList()
            again.forEach { walk(it.by) }
            return true
        }
        val last = steps.removeAt(steps.lastIndex)
        if (last.push) {
            boxes -= player + last.by
            boxes += player
        }
        player -= last.by
        return true
    }

    fun restart(): Boolean {
        if (steps.isEmpty()) return false
        restarted = steps.toList()
        steps.clear()
        player = level.start
        boxes.clear()
        boxes += level.boxes
        return true
    }

    private fun letters(steps: List<Step>) = steps.joinToString("") {
        when (it.by) {
            -1 -> "L"
            1 -> "R"
            -level.width -> "U"
            else -> "D"
        }
    }

    fun save() = "$number;${letters(steps)};${letters(restarted)}"

    companion object {
        /** Null if the text is not a valid save. */
        fun load(saved: String): Game? = runCatching {
            val (number, steps, restarted) = saved.split(";")
            Game(number.toInt()).apply {
                fun replay(letters: String) = letters.forEach {
                    require(walk(listOf(-1, 1, -level.width, level.width)["LRUD".indexOf(it)]))
                }
                if (restarted.isNotEmpty()) {
                    require(steps.isEmpty())
                    replay(restarted)
                    restart()
                }
                replay(steps)
            }
        }.getOrNull()
    }
}
