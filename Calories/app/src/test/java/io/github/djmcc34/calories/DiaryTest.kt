package io.github.djmcc34.calories

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiaryTest {
    private val diary = Diary().apply {
        add(10, 300, "Oats")
        add(10, 95)
        add(11, 500, "Lunch")
    }

    private fun dayIn(zone: String, instant: String) =
        Instant.parse(instant).atZone(ZoneId.of(zone)).toLocalDate().toEpochDay()

    @Test
    fun totalsOneDayOnly() {
        assertEquals(395, diary.total(10))
        assertEquals(500, diary.total(11))
        assertEquals(0, diary.total(12)) // a new day starts at zero
        assertEquals(listOf(11L, 10L), diary.days())
    }

    @Test
    fun newestEntryIsFirst() {
        assertEquals(listOf(95, 300), diary.on(10).map { it.kcal })
    }

    @Test
    fun editingAndDeletingChangeTheTotal() {
        val (last, first) = diary.on(10)
        last.kcal = 100
        assertEquals(400, diary.total(10))
        diary.delete(first)
        assertEquals(100, diary.total(10))
        diary.delete(last)
        assertEquals(listOf(11L), diary.days())
    }

    @Test
    fun dayRollsOverAtLocalMidnight() {
        val before = dayIn("America/Chicago", "2026-12-24T05:59:59Z")
        val after = dayIn("America/Chicago", "2026-12-24T06:00:00Z")
        assertEquals(before + 1, after)
        diary.add(before, 250)
        diary.add(after, 40)
        assertEquals(250, diary.total(before))
        assertEquals(40, diary.total(after))
    }

    @Test
    fun savesEverything() {
        diary.goal = 2000
        diary.foods += Food(5, "Coffee, black; hot")
        diary.add(12, 10, "tab\there\nand line")
        val loaded = Diary.load(diary.save())!!
        assertEquals(diary.save(), loaded.save())
        assertEquals("Coffee, black; hot", loaded.foods[0].name)
        assertEquals("tab here and line", loaded.on(12)[0].name)
        assertEquals(395, loaded.total(10))
        assertTrue(Diary.load(Diary().save())!!.days().isEmpty())
        assertNull(Diary.load("junk"))
    }
}
