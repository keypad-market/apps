package io.github.djmcc34.tally

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalliesTest {
    private val day = LocalDate.of(2026, 12, 23).toEpochDay()
    private val tallies = Tallies().apply {
        add(Tracker("Water", habit = false, goal = 3))
        add(Tracker("Read; \"books\", 10:30", habit = true))
    }
    private val water = tallies.trackers[0]
    private val read = tallies.trackers[1]

    private fun dayIn(zone: String, instant: String) =
        Instant.parse(instant).atZone(ZoneId.of(zone)).toLocalDate().toEpochDay()

    @Test
    fun counterNeedsItsGoal() {
        repeat(2) { tallies.press(0, day) }
        assertFalse(water.done(day))
        tallies.press(0, day)
        assertTrue(water.done(day))
        water.goal = 0
        tallies.press(0, day + 1)
        assertTrue(water.done(day + 1)) // without a goal, any count is enough
    }

    @Test
    fun habitToggles() {
        tallies.press(1, day)
        assertTrue(read.done(day))
        tallies.press(1, day)
        assertFalse(read.done(day))
        tallies.undo()
        assertTrue(read.done(day))
    }

    @Test
    fun newDayStartsAtZeroAndKeepsTheStreak() {
        repeat(3) { d -> tallies.press(1, day + d) }
        assertEquals(3, read.streak(day + 2))
        assertEquals(0, read.count(day + 3))
        assertEquals(3, read.streak(day + 3)) // today can still be done
        assertEquals(0, read.streak(day + 4)) // a whole day was missed
        tallies.press(1, day + 4)
        assertEquals(1, read.streak(day + 4))
        assertEquals(3, read.bestStreak())
    }

    @Test
    fun daysFollowLocalMidnight() {
        val before = dayIn("America/New_York", "2026-12-24T04:59:59Z")
        assertEquals(before + 1, dayIn("America/New_York", "2026-12-24T05:00:00Z"))
        // The night clocks go back has 25 hours but is still one step.
        val fall = dayIn("America/New_York", "2026-11-01T04:00:00Z")
        assertEquals(fall, dayIn("America/New_York", "2026-11-02T04:59:59Z"))
        assertEquals(fall + 1, dayIn("America/New_York", "2026-11-02T05:00:00Z"))
    }

    @Test
    fun timeZoneAndClockChangesKeepOldEntries() {
        val tokyo = dayIn("Asia/Tokyo", "2026-12-23T16:00:00Z")
        val newYork = dayIn("America/New_York", "2026-12-23T16:00:00Z")
        assertEquals(newYork + 1, tokyo)
        tallies.press(1, tokyo - 1)
        tallies.press(1, tokyo)
        assertEquals(1, read.streak(newYork)) // flying back: the later day is kept but not counted yet
        assertEquals(2, read.streak(tokyo))
        assertEquals(1, read.count(tokyo))
    }

    @Test
    fun undoWorksAcrossMidnightAndInOrder() {
        tallies.press(0, day)
        tallies.press(1, day + 1)
        assertEquals(1, tallies.undo())
        assertEquals(0, tallies.undo())
        assertEquals(0, water.count(day))
        assertNull(tallies.undo())
    }

    @Test
    fun editingTheListClearsUndo() {
        tallies.press(0, day)
        tallies.move(0, 1)
        assertEquals("Water", tallies.trackers[1].name)
        assertNull(tallies.undo())
        assertEquals(1, water.count(day))
    }

    @Test
    fun savesEverything() {
        tallies.press(0, day)
        tallies.press(1, day - 1)
        val loaded = Tallies.load(tallies.save())!!
        assertEquals(tallies.save(), loaded.save())
        assertEquals("Read; \"books\", 10:30", loaded.trackers[1].name)
        assertEquals(1, loaded.undo())
        assertEquals(0, Tallies.load(Tallies().save())!!.trackers.size)
        assertNull(Tallies.load("\njunk"))
    }

    @Test
    fun changingAGoalKeepsPastDays() {
        val water = Tracker("Water", habit = false, goal = 2, days = hashMapOf(day - 1 to 2, day to 2))
        water.changeGoal(8, day)
        water.changeGoal(3, day)
        assertEquals(true, water.done(day - 1))
        assertEquals(false, water.done(day))
        val loaded = Tallies.load(Tallies().apply { add(water) }.save())!!.trackers[0]
        assertEquals(3, loaded.goal)
        assertEquals(true, loaded.done(day - 1))
    }

    @Test
    fun unusedNumbersDoNothing() {
        tallies.press(8, day)
        assertNull(tallies.undo())
    }
}
