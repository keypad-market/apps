package io.github.djmcc34.beathopper

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HopperTest {
    private fun level(beats: String) = Level("test", 120, 57, beats)

    /** Plays with a jump at each given beat. */
    private fun play(beats: String, vararg jumps: Double): Hopper {
        val hopper = Hopper(level(beats))
        val ticks = jumps.map { (it * TICKS_PER_BEAT).toInt() }
        while (!hopper.dead && !hopper.done) hopper.step(hopper.ticks in ticks)
        return hopper
    }

    @Test
    fun aJumpLastsOneBeatSoHoldingStaysOnTheBeat() {
        val hopper = Hopper(level("........"))
        val landings = mutableListOf<Float>()
        while (!hopper.done) {
            val wasUp = !hopper.grounded
            hopper.step(press = true)
            if (wasUp && hopper.grounded) landings += hopper.beat
        }
        for ((i, beat) in landings.withIndex()) assertEquals(i + 1f, beat, 0.1f)
        assertTrue(landings.size >= 7)
    }

    @Test
    fun spikesPitsAndWallsStopTheCubeUnlessJumped() {
        for (thing in listOf("s", "d", "g", "u", "f", "n")) {
            assertTrue(thing, play("..$thing....").dead)
            assertFalse(thing, play("..$thing....", 2.0).dead)
        }
        assertTrue("too early", play("..d...", 1.6).dead)
        assertTrue("too late", play("..d...", 2.3).dead)
    }

    @Test
    fun offbeatSpikesNeedAnOffbeatJump() {
        assertFalse(play("..xy..", 2.5).dead)
        assertTrue(play("..xy..", 2.0).dead)
    }

    @Test
    fun walkingOffALedgeIsSafe() {
        assertFalse(play("..u.v...", 2.0).dead)
        assertFalse(play("..P..D...").dead)
    }

    @Test
    fun onlyAPadGetsAcrossTheWidePitAndUpTheHighWall() {
        assertFalse(play("..po...").dead)
        assertFalse(play("..P.D...").dead)
        assertTrue("wide pit without a pad", play("..ro...", 2.0).dead)
        assertTrue("high wall without a pad", play("..R.....", 2.0).dead)
        assertTrue("jumped over the pad", play("..po...", 1.5).dead)
    }

    @Test
    fun aRingGivesASecondJumpToANewPressOnly() {
        for (thing in listOf("..ro...", "..R.....", "..[ro.]..", "..F..ro.F..")) {
            val at = thing.filter { it !in "[]" }.indexOfFirst { it in "rR" }.toDouble()
            for (late in listOf(-0.07, 0.0, 0.07)) assertFalse("$thing $late", play(thing, at, at + 0.5 + late).dead)
            assertTrue(thing, play(thing, at).dead)
        }
        val held = Hopper(level("..ro..."))
        while (!held.dead && !held.done) held.step(held.beat >= 2f)
        assertTrue("held down", held.dead)
        assertTrue("press nowhere near a ring", play("..g..", 2.0, 2.5).beat > 4)
    }

    @Test
    fun platformsCarryTheCubeAndMissingOneIsDeadly() {
        val hopper = Hopper(level("..[f.n.]..."))
        val heights = mutableSetOf<Float>()
        while (!hopper.dead && !hopper.done) {
            hopper.step(hopper.ticks in listOf(2 * TICKS_PER_BEAT, 4 * TICKS_PER_BEAT))
            if (hopper.grounded && level("..[f.n.]...").column(hopper.x.toInt()).floats) heights += hopper.y
        }
        assertFalse(hopper.dead)
        assertEquals(setOf(0f, 1f), heights)
        assertTrue("fell off", play("..[f.n.]...").dead)
        assertTrue("fell off the second", play("..[f.n.]...", 2.0).dead)
    }

    @Test
    fun flippedGravityRunsTheSameLevelOnTheCeiling() {
        val hopper = Hopper(level("..F...F..."))
        while (hopper.beat < 4f) hopper.step(false)
        assertTrue(hopper.flipped && hopper.grounded)
        while (!hopper.done) hopper.step(false)
        assertFalse(hopper.dead || hopper.flipped)
        assertTrue(hopper.grounded)
        for (thing in listOf("s", "d", "g", "u")) {
            assertTrue(thing, play("..F.$thing.").dead)
            assertFalse(thing, play("..F.$thing.", 4.0).dead)
        }
        assertFalse("pad on the ceiling", play("..F.po..F...").dead)
        val high = play("..P..F...F...")
        assertFalse("flip up high", high.dead)
        assertEquals("back on the same floor", 3f, high.y, 0f)
    }

    @Test
    fun flyingRisesWhileHeldAndCrashesIntoPillars() {
        val hopper = Hopper(level("..W....E..."))
        while (hopper.beat < 6f) hopper.step(true)
        assertEquals("slides along the ceiling", SKY - CUBE, hopper.y, 0.01f)
        while (hopper.beat < 7f) hopper.step(false)
        while (!hopper.done) hopper.step(false)
        assertFalse(hopper.dead)
        assertTrue("flew along the floor into a pillar", play("..W..t..E..").dead)
        assertFalse(play("..W..l..E..").dead)
    }

    /** Whether some way of playing gets through, pressing [late] beats off the half-beat grid each time. */
    private fun beatable(level: Level, from: Int, late: Double): Boolean {
        val half = TICKS_PER_BEAT / 2
        val shift = (late * TICKS_PER_BEAT).toInt()
        var alive = listOf(Hopper(level).apply { startAt(from) })
        while (alive.isNotEmpty() && alive.none { it.done }) {
            val next = HashMap<List<Any>, Hopper>()
            for (hopper in alive) {
                val flying = hopper.flying
                val presses = when {
                    flying && hopper.ticks % (TICKS_PER_BEAT / 4) == 0 -> listOf(false, true)
                    flying -> listOf(hopper.held)
                    (hopper.ticks - shift).mod(half) == 0 -> listOf(false, true)
                    else -> listOf(false)
                }
                for (press in presses) {
                    val copy = Hopper(level).apply { copyFrom(hopper) }
                    copy.step(press)
                    if (copy.dead) continue
                    // While flying, close enough counts as the same.
                    next[
                        if (flying) listOf((copy.y * 3).toInt(), copy.climb.toInt(), copy.held)
                        else listOf(copy.y, copy.climb, copy.grounded),
                    ] = copy
                }
            }
            alive = next.values.toList()
        }
        return alive.isNotEmpty()
    }

    @Test
    fun everyLevelIsBeatableEvenWithSloppyTiming() {
        for (level in LEVELS) for (late in listOf(-0.07, 0.0, 0.07)) {
            assertTrue("${level.name} at $late", beatable(level, 0, late))
        }
    }

    /** Presses with the melody; flying, steers for the next opening. */
    private fun follow(hopper: Hopper): Boolean {
        val n = hopper.ticks / TICKS_PER_BEAT
        if (!hopper.flying) return hopper.level.jumpsAt(n).any { (it * TICKS_PER_BEAT).toInt() == hopper.ticks % TICKS_PER_BEAT }
        var low = 0
        var high = 999
        for (i in hopper.x.toInt()..hopper.x.toInt() + 6) {
            val column = hopper.level.column(i)
            if (!column.flying || minOf(high, column.cap) - maxOf(low, column.ground) < 2) break
            low = maxOf(low, column.ground)
            high = minOf(high, column.cap)
        }
        val goal = (low + high) / 2f
        return hopper.y + CUBE / 2 + hopper.climb * 0.25f < goal
    }

    @Test
    fun followingTheMelodyClearsEveryLevel() {
        for (level in LEVELS) {
            val hopper = Hopper(level)
            while (!hopper.dead && !hopper.done) hopper.step(follow(hopper))
            assertFalse("${level.name} died at beat ${hopper.beat} on ${level.beats.drop(hopper.beat.toInt()).take(4)}", hopper.dead)
            assertEquals(100, hopper.percent)
        }
    }

    @Test
    fun everyCheckpointIsSafeAndBeatable() {
        for (level in LEVELS) {
            assertEquals(level.name, 0, level.beats.length % SECTION)
            for (start in 0 until level.beats.length step SECTION) {
                assertEquals("${level.name} at $start", '.', level.beats[start])
                assertTrue("${level.name} from $start", beatable(level, start, 0.0))
            }
        }
    }

    @Test
    fun everyLevelIsLongAndTallAndUsesEverything() {
        for (level in LEVELS) {
            val columns = (0 until level.length).map { level.column(it) }
            assertTrue(level.name, level.beats.length * 60 / level.bpm >= 65)
            assertTrue(level.name, columns.maxOf { it.base } >= 4)
            assertTrue(level.name, columns.minOf { it.base } >= 0)
            assertTrue(level.name, columns.any { it.floats } && columns.any { it.flying } && columns.any { it.flipped })
            assertTrue(level.name, columns.any { it.pad })
            assertFalse(level.name, columns.last().flipped || columns.last().flying)
            // Platforms stay clear of the spikes under them.
            assertTrue(level.name, columns.all { !it.floats || it.slab > it.ground })
        }
    }

    @Test
    fun songsFitTheirLevelsAndDoNotClip() {
        for (level in LEVELS) {
            val song = compose(level)
            assertTrue(song.size >= level.beats.length * framesPerBeat(level))
            val loud = song.count { abs(it.toInt()) >= 29990 }
            assertTrue("${level.name} clips $loud", loud < song.size / 1000)
            assertTrue(song.any { abs(it.toInt()) > 8000 })
        }
        assertNotEquals(compose(LEVELS[0]).size, compose(LEVELS[1]).size)
        assertEquals("every style is used", Groove.entries.toSet(), LEVELS.map { it.groove }.toSet())
    }
}
