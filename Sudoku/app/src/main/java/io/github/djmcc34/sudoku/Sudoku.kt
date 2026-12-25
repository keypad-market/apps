package io.github.djmcc34.sudoku

import kotlin.random.Random

/**
 * Graded by the hardest technique the puzzle forces, never needing a guess:
 * EASY: naked and hidden singles. MEDIUM: also locked candidates and pairs.
 * HARD: also triples, X-wing, swordfish or XY-wing.
 */
enum class Level { EASY, MEDIUM, HARD }

/** Grids are 81 digits in reading order, 0 for empty. */
class Puzzle(val level: Level, val givens: IntArray, val solution: IntArray)

private const val ALL = 0x1FF
private const val EASY_GIVENS = 36

private fun box(i: Int) = i / 27 * 3 + i % 9 / 3

/** Rows, then columns, then boxes. */
private val UNITS = Array(27) { u ->
    IntArray(9) { k ->
        when (u / 9) {
            0 -> u * 9 + k
            1 -> k * 9 + u - 9
            else -> (u - 18) / 3 * 27 + (u - 18) % 3 * 3 + k / 3 * 9 + k % 3
        }
    }
}

private val SEES = Array(81) { a ->
    BooleanArray(81) { b -> a != b && (a / 9 == b / 9 || a % 9 == b % 9 || box(a) == box(b)) }
}

/** Up to [limit] solutions; exactly one from a limit of 2 means the puzzle is unique. */
fun solutions(grid: IntArray, limit: Int = 2, random: Random? = null): List<IntArray> {
    val cells = grid.clone()
    val rows = IntArray(9)
    val cols = IntArray(9)
    val boxes = IntArray(9)
    val found = ArrayList<IntArray>()

    fun flip(i: Int, bit: Int) {
        rows[i / 9] = rows[i / 9] xor bit
        cols[i % 9] = cols[i % 9] xor bit
        boxes[box(i)] = boxes[box(i)] xor bit
    }

    fun search() {
        // Branch on the emptiest choice first; this keeps the tree tiny.
        var best = -1
        var bestMask = 0
        var bestCount = 10
        for (i in 0 until 81) {
            if (cells[i] != 0) continue
            val mask = ALL and (rows[i / 9] or cols[i % 9] or boxes[box(i)]).inv()
            val count = Integer.bitCount(mask)
            if (count < bestCount) {
                best = i
                bestMask = mask
                bestCount = count
                if (count <= 1) break
            }
        }
        if (best < 0) {
            found += cells.clone()
            return
        }
        while (bestMask != 0 && found.size < limit) {
            var bit = Integer.lowestOneBit(bestMask)
            if (random != null) {
                repeat(random.nextInt(Integer.bitCount(bestMask))) {
                    bit = Integer.lowestOneBit(bestMask and (bit or (bit - 1)).inv())
                }
            }
            bestMask = bestMask xor bit
            flip(best, bit)
            cells[best] = Integer.numberOfTrailingZeros(bit) + 1
            search()
            cells[best] = 0
            flip(best, bit)
        }
    }

    for (i in 0 until 81) {
        if (cells[i] == 0) continue
        val bit = 1 shl (cells[i] - 1)
        if ((rows[i / 9] or cols[i % 9] or boxes[box(i)]) and bit != 0) return emptyList()
        flip(i, bit)
    }
    search()
    return found
}

/** The level a uniquely solvable puzzle needs, or null if it needs more than HARD's techniques. */
fun grade(givens: IntArray): Level? {
    val logic = Logic(givens)
    var level = Level.EASY
    while (!logic.solved()) {
        // Always go back to the simplest technique that still makes progress.
        when {
            logic.singles() -> {}
            logic.lockedCandidates() || logic.subsets(2) -> level = maxOf(level, Level.MEDIUM)
            logic.subsets(3) || logic.fish(2) || logic.xyWing() || logic.fish(3) -> level = Level.HARD
            else -> return null
        }
    }
    return level
}

/** Works only by removing candidates. Every technique returns whether it removed any. */
private class Logic(givens: IntArray) {
    private val cand = IntArray(81) { if (givens[it] == 0) ALL else 1 shl (givens[it] - 1) }

    fun solved() = cand.all { Integer.bitCount(it) == 1 }

    private fun remove(cell: Int, bits: Int): Boolean {
        if (cand[cell] and bits == 0) return false
        cand[cell] = cand[cell] and bits.inv()
        return true
    }

    fun singles() = subsets(1)

    /** Naked (n cells share n digits) and hidden (n digits share n cells) subsets. */
    fun subsets(n: Int): Boolean {
        var changed = false
        for (unit in UNITS) {
            changed = cover(n) { r, c -> unit[r] * 9 + c } or changed
            changed = cover(n) { r, c -> unit[c] * 9 + r } or changed
            // Bigger subsets stop at the first find, so simpler techniques get the next turn.
            if (changed && n > 1) return true
        }
        return changed
    }

    /** X-wing for n = 2, swordfish for n = 3. */
    fun fish(n: Int) = (0 until 9).any { d ->
        cover(n) { r, c -> (r * 9 + c) * 9 + d } || cover(n) { r, c -> (c * 9 + r) * 9 + d }
    }

    /**
     * Subsets and fish are one rule: if n lines of a 9x9 table fit in n columns, no other line can
     * use those columns. [at] maps a table position to a candidate, as cell * 9 + digit.
     */
    private inline fun cover(n: Int, at: (Int, Int) -> Int): Boolean {
        val table = IntArray(9)
        for (r in 0 until 9) for (c in 0 until 9) {
            val k = at(r, c)
            if (cand[k / 9] shr (k % 9) and 1 != 0) table[r] = table[r] or (1 shl c)
        }
        var changed = false
        for (lines in 1..ALL) {
            if (Integer.bitCount(lines) != n) continue
            var union = 0
            for (r in 0 until 9) if (lines shr r and 1 != 0) union = union or table[r]
            if (Integer.bitCount(union) != n) continue
            for (r in 0 until 9) {
                if (lines shr r and 1 != 0 || table[r] and union == 0) continue
                for (c in 0 until 9) if (union shr c and 1 != 0) {
                    val k = at(r, c)
                    changed = remove(k / 9, 1 shl (k % 9)) or changed
                }
            }
            if (changed) return true
        }
        return changed
    }

    /** If a digit's places in one unit are all seen by an outside cell, that cell can't hold it. */
    fun lockedCandidates(): Boolean {
        for (unit in UNITS) for (d in 0 until 9) {
            val bit = 1 shl d
            val places = unit.filter { cand[it] and bit != 0 }
            if (places.size !in 2..3) continue
            var changed = false
            for (i in 0 until 81) {
                if (places.all { SEES[i][it] }) changed = remove(i, bit) or changed
            }
            if (changed) return true
        }
        return false
    }

    /** Pivot XY with wings XZ and YZ: one wing must be Z, so cells seeing both wings can't be. */
    fun xyWing(): Boolean {
        val pairs = (0 until 81).filter { Integer.bitCount(cand[it]) == 2 }
        for (p in pairs) for (a in pairs) for (b in pairs) {
            if (a >= b || !SEES[p][a] || !SEES[p][b]) continue
            val z = cand[a] and cand[b]
            if (Integer.bitCount(z) != 1 || cand[p] != cand[a] xor cand[b]) continue
            var changed = false
            for (i in 0 until 81) if (SEES[i][a] && SEES[i][b]) changed = remove(i, z) or changed
            if (changed) return true
        }
        return false
    }
}

/** Removes givens from a random full grid while it stays unique, until one has the right grade. */
fun generate(level: Level, random: Random = Random.Default): Puzzle {
    while (true) {
        val solution = solutions(IntArray(81), 1, random).first()
        val givens = solution.clone()
        var left = 81
        for (i in (0 until 81).shuffled(random)) {
            if (level == Level.EASY && left == EASY_GIVENS) break
            givens[i] = 0
            if (solutions(givens).size == 1) left-- else givens[i] = solution[i]
        }
        if (grade(givens) == level) return Puzzle(level, givens, solution)
    }
}
