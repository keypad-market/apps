package io.github.djmcc34.yetirun

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTest {
    private fun Run.go(seconds: Float, tuck: Boolean = false, brake: Boolean = false, stop: (Run) -> Boolean = { false }) {
        repeat((seconds * 60).toInt()) {
            step(STEP, left = false, right = false, tuck = tuck, brake = brake)
            if (stop(this)) return
        }
    }

    /** A run aimed at the first [thing] found, with clear snow just before it. */
    private fun aimedAt(thing: Thing): Run {
        val run = Run(7)
        for (cy in 10..200) for (cx in -20..20) {
            if (run.thingAt(cx, cy) != thing) continue
            if ((cx - 1..cx + 1).any { run.thingAt(it, cy - 1) != Thing.NONE }) continue
            run.x = run.thingX(cx, cy)
            run.y = run.thingY(cx, cy) - 40
            run.speed = 160f
            return run
        }
        error("no $thing")
    }

    @Test
    fun treesAndRocksCrash() {
        for (thing in listOf(Thing.TREE, Thing.ROCK)) {
            val run = aimedAt(thing)
            run.go(0.5f) { it.crash > 0f }
            assertTrue("$thing", run.crash > 0f)
            assertEquals(0f, run.speed)
            run.go(1.5f)
            assertTrue("skis on after a crash", run.crash <= 0f && run.speed > 0f)
        }
    }

    @Test
    fun hopClearsRocksButNotTrees() {
        val rock = aimedAt(Thing.ROCK)
        rock.jump()
        rock.go(0.4f)
        assertTrue(rock.crash <= 0f)
        val tree = aimedAt(Thing.TREE)
        tree.jump()
        tree.go(0.5f) { it.crash > 0f }
        assertTrue(tree.crash > 0f)
    }

    @Test
    fun nearMissesDoNotCrash() {
        val run = aimedAt(Thing.TREE)
        run.x += 13f
        run.go(0.4f)
        assertTrue(run.crash <= 0f)
    }

    @Test
    fun gatesScoreOnceAndOnlyBetweenTheFlags() {
        val run = aimedAt(Thing.GATE)
        run.go(0.35f)
        assertEquals(GATE_POINTS, run.bonus)
        val wide = aimedAt(Thing.GATE)
        wide.x += GATE_HALF + 2
        wide.go(0.35f)
        assertEquals(0, wide.bonus)
    }

    @Test
    fun finishedTricksScoreAndUnfinishedOnesCrash() {
        val good = aimedAt(Thing.RAMP)
        good.boosts = 0
        good.go(1f) { it.inAir }
        good.turn(1)
        assertTrue(good.spin > 0f)
        good.go(2f) { !it.inAir }
        assertEquals(1, good.boosts)
        assertTrue(good.bonus >= TRICK_POINTS)

        val late = aimedAt(Thing.RAMP)
        late.go(1f) { it.inAir }
        late.go(1f)
        late.turn(1)
        late.go(1f) { !it.inAir }
        assertTrue(late.crash > 0f)
    }

    @Test
    fun turningSidewaysStopsAndTuckingIsFaster() {
        val run = Run(1)
        run.go(1.5f)
        val normal = run.speed
        repeat(3) { run.turn(-1) }
        run.go(1f)
        assertEquals(-SIDEWAYS, run.heading)
        assertEquals(0f, run.speed)
        val tucked = Run(1)
        tucked.go(1.8f, tuck = true)
        assertTrue(tucked.speed > normal)
    }

    /** Skis as well as possible: never crashes, always tucks, boosts whenever it can. */
    private fun chaseSeconds(boosting: Boolean): Float {
        val run = Run(3)
        run.y = YETI_METRES * PER_METRE
        run.speed = 232f
        var seconds = 0f
        while (!run.isCaught && seconds < 600f) {
            // Boosts are topped up for the test; x moves to a lane clear of trees.
            if (boosting) run.boosts = MAX_BOOSTS
            clearLane(run)
            if (boosting && run.boost <= 0f) run.jump()
            run.step(STEP, left = false, right = false, tuck = true, brake = false)
            seconds += STEP
        }
        return seconds
    }

    private fun clearLane(run: Run) {
        val cy = (run.y / CELL).toInt()
        val shift = run.yetiX - run.x
        for (cx in 0..500) {
            if ((cy - 1..cy + 1).all { j -> (cx - 1..cx + 1).all { run.thingAt(it, j) != Thing.TREE && run.thingAt(it, j) != Thing.ROCK } }) {
                run.x = cx * CELL + 30f
                run.yetiX = run.x + shift
                return
            }
        }
    }

    @Test
    fun yetiWaitsThenAlwaysCatchesUp() {
        val early = Run(3)
        early.go(3f)
        assertFalse(early.chased)
        val tucking = chaseSeconds(boosting = false)
        val boosting = chaseSeconds(boosting = true)
        assertTrue("a good chase lasts, was $tucking", tucking > 25f)
        assertTrue("boosting holds him off: $tucking to $boosting", boosting > tucking + 15f)
        assertTrue("but not forever: $boosting", boosting < 200f)
    }

    @Test
    fun oneCrashAsTheYetiWakesIsSurvivable() {
        val run = aimedAt(Thing.TREE)
        run.go(0.5f) { it.crash > 0f }
        run.chased = true
        run.yetiX = run.x - 90
        run.yetiY = run.y - 240
        run.go(1.3f)
        assertTrue(run.crash <= 0f)
        assertFalse(run.isCaught)
    }

    @Test
    fun yetiCatchesAStandingSkierAndTheRunEnds() {
        val run = Run(3)
        run.y = YETI_METRES * PER_METRE
        repeat(3) { run.turn(1) }
        run.go(4f) { it.isCaught }
        assertTrue(run.isCaught)
        run.go(CATCH_SECONDS + 0.1f)
        assertTrue(run.over)
    }

    @Test
    fun savedRunsComeBackTheSame() {
        val run = Run(-123456789)
        run.go(6f, tuck = true)
        run.turn(-1)
        val copy = Run.load(run.save())!!
        assertEquals(run.save(), copy.save())
        assertEquals(run.thingAt(3, 90), copy.thingAt(3, 90))
        assertNull(Run.load(""))
        assertNull(Run.load("1 2 x"))
    }

    @Test
    fun scoresKeepTheBestFive() {
        var scores = Scores.load("")
        for (i in listOf(3, 9, 1, 7, 5, 8)) scores = scores.add(Score(i, i * 10))
        assertEquals(listOf(9, 8, 7, 5, 3), scores.list.map { it.points })
        assertEquals(scores.list, Scores.load(scores.save()).list)
    }
}
