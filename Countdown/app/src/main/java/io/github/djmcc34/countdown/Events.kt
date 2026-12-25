package io.github.djmcc34.countdown

import java.time.DateTimeException
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class Event(val name: String, val date: LocalDate, val yearly: Boolean) {
    /**
     * The day to count to: the next yearly one, or the date itself. February 29 falls on the 28th
     * in shorter years, but the original date is kept, so leap years are right again.
     */
    fun next(today: LocalDate): LocalDate {
        if (!yearly || date >= today) return date
        val thisYear = date.withYear(today.year)
        return if (thisYear >= today) thisYear else date.withYear(today.year + 1)
    }

    /** Whole calendar days, so clock changes and time zones don't matter. Negative if it has passed. */
    fun days(today: LocalDate) = ChronoUnit.DAYS.between(today, next(today))
}

/** Upcoming events first, soonest on top, then past ones, latest on top. */
fun sorted(events: List<Event>, today: LocalDate) = events.sortedWith(
    compareBy<Event> { it.days(today) < 0 }.thenBy { Math.abs(it.days(today)) }.thenBy { it.name.lowercase() },
)

/** Null unless the digits are a real date as MMDDYYYY. */
fun parseDate(digits: String): LocalDate? {
    if (digits.length != 8 || !digits.all { it in '0'..'9' }) return null
    return try {
        LocalDate.of(digits.substring(4).toInt(), digits.substring(0, 2).toInt(), digits.substring(2, 4).toInt())
            .takeIf { it.year >= 1000 }
    } catch (_: DateTimeException) {
        null
    }
}

fun digits(date: LocalDate) = "%02d%02d%04d".format(java.util.Locale.ROOT, date.monthValue, date.dayOfMonth, date.year)

/** One line per event with the name last, as it may hold any character except a line break. */
fun save(events: List<Event>) =
    events.joinToString("\n") { "${it.date.toEpochDay()};${it.yearly};${it.name.replace('\n', ' ')}" }

/** Null if the text is not a valid save. */
fun load(saved: String): List<Event>? = runCatching {
    saved.split("\n").filter { it.isNotEmpty() }.map {
        val (day, yearly, name) = it.split(";", limit = 3)
        Event(name, LocalDate.ofEpochDay(day.toLong()), yearly.toBooleanStrict())
    }
}.getOrNull()
