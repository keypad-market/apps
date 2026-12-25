package io.github.djmcc34.meditate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SessionTest {
    private val min = 60_000L
    private val boot = 5_000_000L

    private fun started(length: Long, interval: Long = 0) = Session(length * min, interval * min).apply { resume(boot) }

    @Test
    fun countsDownAndStopsAtZero() {
        val s = started(5)
        assertEquals(5 * min, s.remaining(boot))
        assertEquals(4 * min, s.remaining(boot + min))
        assertEquals(0, s.remaining(boot + 9 * min))
    }

    @Test
    fun pausedTimeDoesNotCount() {
        val s = started(5)
        s.pause(boot + min)
        assertFalse(s.running)
        assertEquals(4 * min, s.remaining(boot + 60 * min))
        s.resume(boot + 60 * min)
        assertEquals(3 * min, s.remaining(boot + 61 * min))
        assertEquals(3 * min, s.untilBell(boot + 61 * min))
    }

    @Test
    fun onlyTheEndBellWithoutAnInterval() {
        val s = started(5)
        assertEquals(Bell.NONE, s.takeBell(boot + 4 * min))
        assertEquals(5 * min, s.untilBell(boot))
        assertEquals(Bell.END, s.takeBell(boot + 5 * min))
    }

    @Test
    fun intervalBellsThenEnd() {
        val s = started(5, 2)
        assertEquals(2 * min, s.untilBell(boot))
        assertEquals(Bell.INTERVAL, s.takeBell(boot + 2 * min + 30))
        assertEquals(Bell.NONE, s.takeBell(boot + 2 * min + 40))
        assertEquals(Bell.INTERVAL, s.takeBell(boot + 4 * min))
        assertEquals(min, s.untilBell(boot + 4 * min))
        assertEquals(Bell.END, s.takeBell(boot + 5 * min))
    }

    @Test
    fun intervalLandingOnTheEndRingsOnce() {
        val s = started(4, 2)
        assertEquals(Bell.INTERVAL, s.takeBell(boot + 2 * min))
        assertEquals(Bell.END, s.takeBell(boot + 4 * min))
        assertEquals(Bell.END, started(5, 10).takeBell(boot + 5 * min))
    }

    @Test
    fun slightlyEarlyAlarmRingsOnceAndLateOneSkipsMissed() {
        val s = started(10, 1)
        assertEquals(Bell.INTERVAL, s.takeBell(boot + min - 20))
        assertEquals(min + 20, s.untilBell(boot + min - 20))
        assertEquals(Bell.INTERVAL, s.takeBell(boot + 4 * min + 5))
        assertEquals(min - 5, s.untilBell(boot + 4 * min + 5))
    }

    @Test
    fun survivesSaving() {
        val s = started(10, 3)
        s.takeBell(boot + 3 * min)
        s.pause(boot + 4 * min)
        val loaded = Session.load(s.save())!!
        assertEquals(6 * min, loaded.remaining(boot + 50 * min))
        assertEquals(2 * min, loaded.untilBell(boot))
        assertNull(Session.load("junk"))
    }

    @Test
    fun streakCountsDaysNotSittings() {
        val log = listOf(1L, 5, 6, 6, 7).map { Sitting(it, 10) }
        assertEquals(3, streak(log, 7))
        assertEquals(3, streak(log, 8)) // today not done yet
        assertEquals(0, streak(log, 9))
        assertEquals(1, streak(log, 1))
        assertEquals(0, streak(emptyList(), 1))
    }

    @Test
    fun logSurvivesSaving() {
        val log = listOf(Sitting(20810, 10), Sitting(20811, 5))
        val saved = saveLog(log)
        assertEquals(saved.trim(), saved) // preferences don't keep a trailing line break intact
        assertEquals(saved, saveLog(loadLog("  $saved\n    ")))
        assertEquals(0, loadLog("").size)
    }
}
