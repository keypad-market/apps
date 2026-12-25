package io.github.djmcc34.risingtower

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TowerTest {
    /** Leaves only row 0 plus one platform of [kind] at x 120. */
    private fun single(kind: Kind, height: Float = 40f) = Tower(Random(1)).apply {
        for (i in 0 until KEPT) rowY[i] = 100000f + i
        rowY[0] = 0f
        rowX[1] = 120f
        rowY[1] = height
        rowWidth[1] = 40f
        rowKind[1] = kind
        rowItem.fill(Item.NONE)
    }

    private fun Tower.go(seconds: Float, left: Boolean = false, right: Boolean = false, until: () -> Boolean = { false }) {
        repeat((seconds * 60).toInt()) {
            step(STEP, left, right)
            if (until()) return
        }
    }

    @Test
    fun platformsCatchFallsButLetRisesThrough() {
        val tower = single(Kind.SOLID)
        tower.climb = HOP
        tower.go(0.3f)
        assertTrue("rose through it", tower.y > 40f && tower.row == 0)
        tower.go(1f) { tower.row == 1 }
        assertEquals(1, tower.row)
        assertEquals(40f, tower.y)
        assertTrue("hops by itself", tower.climb > 0f)
    }

    @Test
    fun missingAPlatformFallsPast() {
        val tower = single(Kind.SOLID)
        tower.x = 120f + 20f + FOOT + 2f
        tower.climb = HOP
        tower.go(0.9f)
        assertEquals(0, tower.row)
    }

    @Test
    fun platformsReachAcrossTheEdge() {
        val tower = single(Kind.SOLID)
        tower.rowX[1] = 5f
        tower.x = 235f
        tower.climb = HOP
        tower.go(1f) { tower.row == 1 }
        assertEquals(1, tower.row)
        assertEquals(10f, around(235f, 5f))
        assertEquals(-10f, around(5f, 235f))
    }

    @Test
    fun crumblingPlatformsBreakThenComeBack() {
        val tower = single(Kind.CRUMBLING)
        tower.climb = HOP
        tower.go(1f) { tower.row == 1 }
        assertTrue(tower.isThere(1))
        tower.go(0.5f)
        assertFalse(tower.isThere(1))
        tower.go(2.6f)
        assertTrue(tower.isThere(1))
    }

    @Test
    fun springsThrowHigherThanHops() {
        val plain = single(Kind.SOLID)
        val spring = single(Kind.SPRING)
        for (tower in listOf(plain, spring)) {
            tower.climb = HOP
            tower.go(2f)
        }
        assertTrue(spring.top > plain.top + 80f)
    }

    /** Steers like a player using one key at a time; gives the rows climbed. */
    private fun climb(tower: Tower, seconds: Int, lava: Boolean): Int {
        for (tick in 0 until seconds * 60) {
            if (!lava) tower.floor = tower.y - 250f
            val goal = (tower.row + 1) % KEPT
            val gap = around(tower.x, tower.platformX(goal))
            tower.step(STEP, gap < -8f, gap > 8f)
            if (tower.over) break
        }
        return tower.row
    }

    @Test
    fun everyRowCanBeReached() {
        for (seed in 0 until 40) {
            val tower = Tower(Random(seed))
            var row = 0
            // Each row must fall within a few hops, all the way through the hardest heights.
            while (tower.y < 14000f) {
                climb(tower, 8, lava = false)
                assertTrue("seed $seed stuck at row $row", tower.row > row)
                row = tower.row
            }
        }
    }

    @Test
    fun rowsStayWithinReachOfTheOneBelow() {
        val tower = Tower(Random(5))
        repeat(200) {
            for (n in maxOf(1, tower.rows - KEPT + 1) until tower.rows) {
                val gap = tower.rowY[n % KEPT] - tower.rowY[(n - 1) % KEPT]
                val side = abs(around(tower.rowX[(n - 1) % KEPT], tower.rowX[n % KEPT]))
                assertTrue(side <= Tower.reach(gap) + 0.01f)
            }
            climb(tower, 1, lava = false)
        }
    }

    @Test
    fun lavaSpeedsUpAndEndsTheRun() {
        val idle = Tower(Random(2))
        idle.go(30f)
        assertTrue(idle.over)
        val high = Tower(Random(2))
        val slowStart = high.floorSpeed
        high.top = 10000f
        assertTrue(high.floorSpeed > slowStart * 2)
        high.item = Item.SLOW
        val before = high.floorSpeed
        high.useItem()
        assertTrue(high.floorSpeed < before / 3)
    }

    @Test
    fun aSteadyPlayerOutrunsTheLavaForAWhile() {
        val tower = Tower(Random(9))
        climb(tower, 60, lava = true)
        assertTrue("reached ${tower.metres} m", tower.metres > 120)
    }

    @Test
    fun doubleJumpWorksInMidAirOnce() {
        val tower = single(Kind.SOLID)
        tower.item = Item.DOUBLE
        tower.climb = -100f
        tower.useItem()
        assertTrue(tower.climb > HOP)
        assertEquals(Item.NONE, tower.item)
        tower.climb = -100f
        tower.useItem()
        assertEquals(-100f, tower.climb)
    }

    @Test
    fun savedClimbsComeBackTheSame() {
        val tower = Tower(Random(4))
        climb(tower, 20, lava = false)
        assertEquals(tower.save(), Tower.load(tower.save())!!.save())
        assertNull(Tower.load(""))
        assertNull(Tower.load("1 2 3"))
    }
}
