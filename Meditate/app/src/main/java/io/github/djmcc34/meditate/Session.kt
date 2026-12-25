package io.github.djmcc34.meditate

enum class Bell { NONE, INTERVAL, END }

/**
 * One sitting. Every [now] is milliseconds since boot, which clock and time zone changes don't touch.
 * [interval] is 0 for no interval bell.
 */
class Session(
    val length: Long,
    private val interval: Long,
    private var before: Long = 0,
    private var since: Long = NOT_RUNNING,
    private var bellAt: Long = if (interval in 1 until length) interval else length,
) {
    val running get() = since != NOT_RUNNING

    fun elapsed(now: Long) = minOf(length, before + if (running) now - since else 0)
    fun remaining(now: Long) = length - elapsed(now)

    fun resume(now: Long) {
        if (!running) since = now
    }

    fun pause(now: Long) {
        before = elapsed(now)
        since = NOT_RUNNING
    }

    fun untilBell(now: Long) = maxOf(0, bellAt - elapsed(now))

    /** The bell that is due now, moving on to the next one. Missed interval bells are skipped. */
    fun takeBell(now: Long): Bell {
        // An alarm may land a moment early; ring it rather than wait again.
        val at = elapsed(now) + EARLY_MS
        if (at < bellAt) return Bell.NONE
        if (at >= length) return Bell.END
        while (bellAt <= at) bellAt = minOf(bellAt + interval, length)
        return Bell.INTERVAL
    }

    fun save() = "$length;$interval;$before;$since;$bellAt"

    companion object {
        private const val NOT_RUNNING = -1L
        private const val EARLY_MS = 500L

        fun load(saved: String): Session? = runCatching {
            val (length, interval, before, since, bellAt) = saved.split(";").map { it.toLong() }
            Session(length, interval, before, since, bellAt)
        }.getOrNull()
    }
}

/** A finished sitting, on a local calendar date stored as an epoch day. */
class Sitting(val day: Long, val minutes: Int)

/** Must not end in a line break: preferences add spaces after one when they are read back. */
fun saveLog(log: List<Sitting>) = log.joinToString(",") { "${it.day};${it.minutes}" }

fun loadLog(saved: String) = saved.split(",").mapNotNull { item ->
    val parts = item.trim().split(";").mapNotNull { it.toLongOrNull() }
    if (parts.size == 2) Sitting(parts[0], parts[1].toInt()) else null
}

/** Days in a row with a sitting. Today only breaks the streak once it is over. */
fun streak(log: List<Sitting>, today: Long): Int {
    val days = log.map { it.day }.toSet()
    var day = if (today in days) today else today - 1
    var n = 0
    while (day in days) {
        n++
        day--
    }
    return n
}
