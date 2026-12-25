package io.github.djmcc34.countdown

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.TimeZone

class EventsTest {
    private fun day(s: String) = LocalDate.parse(s)
    private fun once(date: String) = Event("x", day(date), false)
    private fun yearly(date: String) = Event("x", day(date), true)

    @Test fun oneOffEvents() {
        assertEquals(0, once("2026-12-25").days(day("2026-12-25")))
        assertEquals(1, once("2027-01-01").days(day("2026-12-31")))
        assertEquals(-3, once("2026-12-22").days(day("2026-12-25")))
        assertEquals(366, once("2028-12-31").days(day("2027-12-31")))
    }

    @Test fun yearlyEvents() {
        assertEquals(0, yearly("1990-06-15").days(day("2026-06-15")))
        assertEquals(364, yearly("1990-06-15").days(day("2026-06-16")))
        assertEquals(1, yearly("1990-01-01").days(day("2026-12-31")))
        // One that starts later doesn't count to an earlier year.
        assertEquals(day("2028-03-01"), yearly("2028-03-01").next(day("2026-01-01")))
    }

    @Test fun leapDay() {
        val event = yearly("2004-02-29")
        assertEquals(day("2027-02-28"), event.next(day("2027-01-01")))
        assertEquals(0, event.days(day("2027-02-28")))
        assertEquals(day("2028-02-29"), event.next(day("2027-03-01")))
        assertEquals(1, event.days(day("2028-02-28")))
        assertEquals(day("2029-02-28"), event.next(day("2028-03-01")))
    }

    @Test fun clockChangesDoNotMatter() {
        val before = TimeZone.getDefault()
        try {
            for (zone in listOf("America/New_York", "Pacific/Apia", "UTC")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals(2, once("2027-03-15").days(day("2027-03-13"))) // US spring change
                assertEquals(2, once("2027-11-08").days(day("2027-11-06"))) // and autumn
            }
        } finally {
            TimeZone.setDefault(before)
        }
    }

    @Test fun soonestFirstThenLatestPast() {
        val events = listOf("2026-01-01", "2027-05-01", "2026-12-01", "2026-12-24").map(::once) + yearly("2000-12-25")
        assertEquals(
            listOf("2026-12-24", "2000-12-25", "2027-05-01", "2026-12-01", "2026-01-01"),
            sorted(events, day("2026-12-23")).map { it.date.toString() },
        )
    }

    @Test fun typedDates() {
        assertEquals(day("2026-12-25"), parseDate("12252026"))
        assertEquals(day("2028-02-29"), parseDate("02292028"))
        for (bad in listOf("02292027", "13012026", "00102026", "04312026", "1225", "", "01010000")) assertNull(bad, parseDate(bad))
        assertEquals("07042027", digits(day("2027-07-04")))
    }

    @Test fun saveRoundTrips() {
        val events = listOf(Event("Mom; dad's day", day("2027-02-01"), true), once("1969-07-20"))
        assertEquals(events, load(save(events)))
        assertEquals(emptyList<Event>(), load(save(emptyList())))
        assertNull(load("junk"))
        assertFalse(save(listOf(Event("a\n", day("2027-02-01"), true))).endsWith("\n"))
    }
}
