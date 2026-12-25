package io.github.djmcc34.sokoban

import org.junit.Assert.*
import org.junit.Test

class GameTest {
    @Test fun walksPushesAndStops() {
        val game = Game(0)
        val start = game.save()
        // Try everything from everywhere: no step may enter a wall or push two things.
        val random = java.util.Random(1)
        repeat(2000) {
            val (dr, dc) = listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)[random.nextInt(4)]
            val by = dr * game.level.width + dc
            val to = game.player + by
            val blocked = to in game.level.walls ||
                to in game.boxes && (to + by in game.level.walls || to + by in game.boxes)
            val boxes = game.boxes.toSet()
            val solved = game.solved
            assertEquals(!blocked && !solved, game.move(dr, dc))
            assertEquals(boxes.size, game.boxes.size)
            if (!blocked && !solved && to in boxes) assertTrue(to + by in game.boxes)
            if (solved) game.restart()
        }
        while (game.moves > 0) assertTrue(game.undo())
        assertEquals(Game(0).player, game.player)
        assertEquals(Game(0).boxes, game.boxes)
        assertEquals(start.substringBefore(";"), game.save().substringBefore(";"))
    }

    private fun walkSome(game: Game) = listOf(0 to 1, 1 to 0, 0 to -1, -1 to 0).forEach { (r, c) -> game.move(r, c) }

    @Test fun undoTakesBackARestart() {
        val game = Game(3)
        walkSome(game)
        assertTrue(game.moves > 0)
        val before = game.save()
        assertTrue(game.restart())
        assertEquals(0, game.moves)
        val loaded = Game.load(game.save())!!
        assertTrue(loaded.undo())
        assertEquals(before, loaded.save())
        game.undo()
        assertEquals(before, game.save())
    }

    @Test fun saveRoundTripsAndRejectsJunk() {
        val game = Game(5)
        walkSome(game)
        val loaded = Game.load(game.save())!!
        assertEquals(game.player, loaded.player)
        assertEquals(game.boxes, loaded.boxes)
        assertNull(Game.load(""))
        assertNull(Game.load("999;;"))
        assertNull(Game.load("0;" + "L".repeat(20) + ";"))
    }

    @Test fun levelsAreWellFormed() {
        assertTrue(LEVELS.size >= 30)
        assertEquals(LEVELS.size, LEVELS.map { it.rows }.toSet().size)
        for (level in LEVELS) {
            assertTrue(level.width <= 10 && level.height <= 10) // cells of 24px or more
            assertEquals(level.goals.size, level.boxes.size)
            assertTrue(level.floor.containsAll(level.goals + level.boxes))
            // Closed: the floor never reaches the edge of the grid.
            assertTrue(level.floor.all { it % level.width in 1 until level.width - 1 && it / level.width in 1 until level.height - 1 })
        }
    }

    /** Fewest pushes, or null if unsolvable. Searches forward, independently of how the levels were made. */
    private fun solve(level: Level): Int? {
        val dirs = listOf(-1, 1, -level.width, level.width)
        fun reach(boxes: Set<Int>, from: Int): Set<Int> {
            val seen = hashSetOf(from)
            val queue = ArrayDeque(seen)
            while (queue.isNotEmpty()) {
                val cell = queue.removeFirst()
                for (d in dirs) if (cell + d in level.floor && cell + d !in boxes && seen.add(cell + d)) queue += cell + d
            }
            return seen
        }
        // Cells from which a lone box can still be pushed to some goal.
        val live = HashSet(level.goals)
        val pull = ArrayDeque(live)
        while (pull.isNotEmpty()) {
            val cell = pull.removeFirst()
            for (d in dirs) if (cell + d in level.floor && cell + d + d in level.floor && live.add(cell + d)) pull += cell + d
        }
        val seen = HashSet<Pair<Set<Int>, Int>>()
        var states = listOf(level.boxes to level.start)
        var pushes = 0
        while (states.isNotEmpty()) {
            val next = ArrayList<Pair<Set<Int>, Int>>()
            for ((boxes, player) in states) {
                if (boxes == level.goals) return pushes
                val area = reach(boxes, player)
                if (!seen.add(boxes to area.min())) continue
                for (box in boxes) for (d in dirs) {
                    if (box - d in area && box + d in live && box + d !in boxes) next += (boxes - box + (box + d)) to box
                }
            }
            states = next
            pushes++
        }
        return null
    }

    @Test fun everyLevelIsSolvable() {
        val pushes = LEVELS.indices.toList().parallelStream().map { i -> solve(LEVELS[i]) ?: -(i + 1) }.toList()
        println("fewest pushes: $pushes")
        assertEquals("unsolvable levels", emptyList<Int>(), pushes.filter { it < 0 })
        assertTrue(pushes.first() < 8 && pushes.last() > 40)
    }
}
