package io.github.djmcc34.lampoffour

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameTest {
    private val party = listOf(0, 1, 3, 4)

    @Test
    fun tablesAreComplete() {
        assertEquals(8, TABLES.classes.size)
        assertEquals(11, TABLES.shapes.size)
        assertEquals(11, TABLES.contents.size)
        assertTrue(TABLES.events.size >= 30)
        for (tier in 1..4) assertTrue(TABLES.foes.count { it.tier == tier } >= 3)
        val known = setOf("oil", "heal", "hurt", "hurtall", "item", "gear", "ember", "fight", "herb", "mend", "none")
        for (e in TABLES.events) {
            assertTrue(e.name, e.choices.size in 2..3 && e.text.isNotBlank())
            for (c in e.choices) {
                assertTrue("${e.name}: ${c.good}", c.good == "-" || TABLES.classes.any { it.id == c.good })
                assertTrue("${e.name}: ${c.label}", c.label.length <= 34)
                for (r in listOf(c.then, c.otherwise)) for (word in r.effects) assertTrue("${e.name}: $word", word.trimEnd { it.isDigit() || it == '+' || it == '-' } in known)
            }
        }
        for (f in TABLES.foes) assertTrue(f.name, f.deeds.all { it.kind in "FBARODHWC" } && f.deeds.any { it.kind in "FBRA" })
    }

    @Test
    fun theSameSeedGivesTheSameRun() {
        for (seed in 1L..40L) {
            val one = CarefulBot(seed).play(newGame(seed, party))
            val two = newGame(seed, party)
            one.choices.forEach(two::choose)
            assertEquals(one.log, two.log)
            assertEquals(one.phase, two.phase)
        }
        assertTrue(CarefulBot(1).play(newGame(1, party)).log != CarefulBot(1).play(newGame(2, party)).log)
    }

    @Test
    fun aSavedRunGoesOnTheSame() {
        val rules = rulesOf(TABLES)
        for (seed in 1L..30L) {
            val whole = SimpleBot(seed).play(newGame(seed, party))
            val half = SavedRun(seed, 0, false, party.map { Member(it) }, whole.choices.take(whole.choices.size / 2))
            val again = SavedRun.decode(half.encode(rules), rules)!!.replay(TABLES)
            assertEquals(whole.log.take(again.log.size), again.log)
            whole.choices.drop(again.choices.size).forEach(again::choose)
            assertEquals(whole.log, again.log)
        }
        assertNull(SavedRun.decode(null, rules))
        assertNull(SavedRun.decode(SavedRun(1, 0, false, emptyList(), emptyList()).encode(rules + 1), rules))
        assertNotNull(SavedRun.decode(SavedRun(1, 0, false, party.map { Member(it) }, emptyList()).encode(rules), rules)?.replay(TABLES))
    }

    @Test
    fun theRosterComesBack() {
        val roster = Roster(8)
        roster.finish(listOf(0, 2), 9, true, 0, false)
        assertTrue(roster.canRise(2) && !roster.canRise(1))
        roster.rise(2, true)
        val again = Roster.decode(roster.encode(), 8)
        assertEquals(2, again.level(2))
        assertEquals(1, again.embers[2])
        assertEquals(1, again.deepest)
        assertEquals(1, Roster.decode(null, 8).level(0))
        repeat(2) { again.finish(listOf(5), 6, true, 0, true) }
        assertEquals(6, again.embers[5]) // the lesson pays once
        assertEquals(1, again.runs)
    }

    /** Every room can be reached, doors lead both ways, nothing overlaps, and there is a way on until the last room. */
    @Test
    fun mapsAreConnected() {
        for (seed in 1L..3000L) {
            val rng = Rng(seed)
            val d = Dungeon(TABLES, rng)
            var last = false
            while (!last) {
                val open = d.rooms.flatMapIndexed { i, r -> (0..3).filter { r.doors[it]?.to == -1 }.map { i to it } }
                assertTrue("closed: $seed", open.isNotEmpty())
                val (from, side) = open[rng.below(open.size)]
                val id = d.open(from, side, d.rooms.size >= 17)
                last = d.rooms[id].content == "last"
                val cells = d.rooms.flatMap { it.cells }
                assertEquals("$seed", cells.size, cells.toSet().size)
                assertTrue(cells.all { it.first in 0 until MAP_WIDTH && it.second in 0 until MAP_HEIGHT })
                d.rooms.forEachIndexed { i, r -> r.doors.forEachIndexed { s, door ->
                    if (door == null) return@forEachIndexed
                    assertTrue(door.x to door.y in r.cells)
                    val x = door.x + DX[s]
                    val y = door.y + DY[s]
                    if (door.to < 0) assertEquals("$seed", -1, d.roomAt(x, y))
                    else {
                        assertEquals("$seed", door.to, d.roomAt(x, y))
                        val back = d.rooms[door.to].doors[(s + 2) % 4]!!
                        assertEquals("$seed", i, back.to)
                        assertEquals("$seed", x to y, back.x to back.y)
                    }
                } }
            }
            assertTrue("$seed: only ${d.rooms.size}", d.rooms.size >= 8)
            val seen = hashSetOf(0)
            val queue = ArrayDeque(listOf(0))
            while (queue.isNotEmpty()) d.rooms[queue.removeFirst()].doors.forEach { if (it != null && it.to >= 0 && seen.add(it.to)) queue += it.to }
            assertEquals(d.rooms.size, seen.size)
        }
    }

    /** Following the way always opens the whole map, and ends at the Great Lamp. */
    @Test
    fun theWayLeadsOn() {
        for (seed in 1L..200L) {
            val g = newGame(seed, party)
            val bot = CarefulBot(seed)
            while (g.options.isNotEmpty()) {
                if (g.phase == Phase.EXPLORE) {
                    val way = g.way()
                    if (way.isNotEmpty()) {
                        for (side in way.dropLast(1)) g.choose(g.options.indexOfFirst { it.kind == 'D' && it.number == side })
                        assertEquals(Phase.EXPLORE, g.phase)
                        val rooms = g.dungeon.rooms.size
                        g.choose(g.options.indexOfFirst { it.kind == 'D' && it.number == way.last() })
                        assertTrue("$seed", g.dungeon.rooms.size == rooms + 1 || g.phase == Phase.LAST)
                        continue
                    }
                }
                g.choose(bot.pick(g))
            }
        }
    }

    @Test
    fun fledFoesStayAndTheWayGoesAround() {
        var seen = 0
        for (seed in 1L..60L) {
            val g = newGame(seed, party)
            val bot = CarefulBot(seed)
            while (g.phase != Phase.FIGHT) g.choose(bot.pick(g))
            g.choose(g.options.indexOfFirst { it.act!!.move == FLEE })
            if (g.phase != Phase.EXPLORE) continue
            seen++
            val side = (0..3).first { s -> g.dungeon.rooms[g.room].doors[s]?.let { it.to >= 0 && !g.dungeon.rooms[it.to].done } == true }
            assertTrue("$seed", g.way().firstOrNull() != side)
            g.choose(g.options.indexOfFirst { it.kind == 'D' && it.number == side })
            assertEquals(Phase.FIGHT, g.phase)
        }
        assertTrue(seen > 50)
    }

    private fun fight(kinds: List<Int>, foe: String, count: Int = 1, dice: List<Int>): Fight {
        val heroes = kinds.map { Hero(TABLES.classes[it], 0, 0) }
        val f = Fight(TABLES, Party(heroes, IntArray(4) { heroes[it].kind.health }, 10, 5, arrayListOf()), ArrayList(List(count) { TABLES.foes.first { it.name == foe }.let { Foe(it, it.health) } }), 0, Rng(3)) { }
        f.start()
        dice.forEachIndexed { i, d -> f.dice[i] = d }
        return f
    }

    @Test
    fun blowsAndBlocks() {
        val f = fight(listOf(0, 1, 2, 4), "Tin watchman", 2, listOf(6, 4, 3, 2)) // health 6, armor 2
        f.act(Act(6, STRIKE, 0))
        assertEquals(5, f.foes[0].health)
        f.act(Act(4, GUARD, -1))
        assertEquals(3, f.block[1])
        f.act(Act(3, OWN, -1)) // Flare: 3 to all, less the armor
        assertEquals(listOf(4, 5), f.foes.map { it.health })
        assertEquals(9, f.party.oil)
        assertTrue(f.acts().none { it.move == OWN }) // Trick needs an odd die
    }

    @Test
    fun ownMoves() {
        val f = fight(listOf(0, 5, 7, 6), "Tin watchman", 1, listOf(5, 1, 2, 4))
        f.act(Act(5, OWN, 0))
        assertEquals(0, f.foes[0].armor)
        assertEquals(3, f.foes[0].health)
        f.act(Act(1, OWN, 0))
        assertEquals(1, f.foes[0].health)
        f.act(Act(2, OWN, 0)) // Point does 1 itself
        assertTrue(f.won)
    }

    @Test
    fun theBackIsFurtherAwayAndMovesUp() {
        val f = fight(listOf(1, 1, 3, 4), "Coal imp", 1, listOf(6, 6, 6, 6))
        assertEquals(2, f.strikeOf(2, 6))
        assertEquals(3, f.strikeOf(3, 6))
        f.party.health[0] = 0
        f.party.health[1] = 0
        assertEquals(3, f.strikeOf(2, 6))
    }

    @Test
    fun lostWhenAllHaveFallen() {
        val f = fight(party, "Coal imp", 1, listOf(1, 1, 1, 1))
        f.party.health.fill(0)
        assertTrue(f.lost && f.over)
        assertFalse(f.won)
    }

    @Test
    fun theLessonIsShortAndKind() {
        var won = 0
        for (seed in 1L..200L) {
            val g = Game(TABLES, seed, party.map { Member(it) }, 0, lesson = true)
            SimpleBot(seed).play(g)
            assertTrue(g.dungeon.rooms.size <= 6)
            if (g.phase == Phase.WON) won++
        }
        assertTrue("$won of 200", won > 150)
    }

    @Test
    fun eventsDontRepeat() {
        for (seed in 1L..50L) {
            val g = CarefulBot(seed).play(newGame(seed, party))
            for (e in TABLES.events) assertTrue(g.log.count { it == e.text } <= 1)
            for (f in TABLES.foes) assertTrue(f.name, g.log.count { it == f.greeting } <= if (f.tier == 2) 2 else 1)
        }
    }
}
