package io.github.djmcc34.tally

const val MAX_TRACKERS = 9
private const val MAX_UNDO = 50

/**
 * [days] maps a local calendar date, as an epoch day, to that day's count. Dates are fixed when an
 * entry is made, so changing the time zone or clock later never moves old entries.
 */
class Tracker(var name: String, val habit: Boolean, var goal: Int = 0, val days: MutableMap<Long, Int> = HashMap()) {
    /** Earlier goals, each keyed by the last day it applied, so changing [goal] leaves the past alone. */
    val oldGoals = java.util.TreeMap<Long, Int>()

    fun count(day: Long) = days[day] ?: 0

    fun done(day: Long) = count(day) >= maxOf(1, oldGoals.ceilingEntry(day)?.value ?: goal)

    fun changeGoal(new: Int, today: Long) {
        // A second change on the same day keeps the goal that yesterday really had.
        if (new != goal) oldGoals.putIfAbsent(today - 1, goal)
        goal = new
    }

    /** Days in a row up to today. Today only breaks the streak once it is over. */
    fun streak(today: Long): Int {
        var day = if (done(today)) today else today - 1
        var n = 0
        while (done(day)) {
            n++
            day--
        }
        return n
    }

    fun bestStreak() = days.keys.filter { done(it) && !done(it + 1) }.maxOfOrNull { streak(it) } ?: 0
}

/** All trackers and the undo list. Plain Kotlin, so it can be unit tested. */
class Tallies {
    val trackers = ArrayList<Tracker>()

    private class Entry(val index: Int, val day: Long, val change: Int)
    private val undo = ArrayList<Entry>()

    /** Adds one, or toggles a yes/no habit. */
    fun press(index: Int, today: Long) {
        val tracker = trackers.getOrNull(index) ?: return
        val change = if (tracker.habit && tracker.done(today)) -1 else 1
        change(index, today, change)
        undo += Entry(index, today, change)
        if (undo.size > MAX_UNDO) undo.removeAt(0)
    }

    /** Returns the tracker whose last entry was taken back, or null. */
    fun undo(): Int? {
        val last = undo.removeLastOrNull() ?: return null
        change(last.index, last.day, -last.change)
        return last.index
    }

    private fun change(index: Int, day: Long, by: Int) {
        val days = trackers[index].days
        val count = trackers[index].count(day) + by
        if (count > 0) days[day] = count else days -= day
    }

    /** Undo entries point at positions, so any change to the list drops them. */
    fun add(tracker: Tracker) {
        check(trackers.size < MAX_TRACKERS)
        trackers += tracker
        undo.clear()
    }

    fun delete(index: Int) {
        trackers.removeAt(index)
        undo.clear()
    }

    fun move(from: Int, to: Int) {
        trackers.add(to, trackers.removeAt(from))
        undo.clear()
    }

    /** One line for undo, then one per tracker with the name last, as it may hold any character. */
    fun save() = (listOf(undo.joinToString(",") { "${it.index}:${it.day}:${it.change}" }) + trackers.map { t ->
        val days = t.days.entries.joinToString(",") { "${it.key}:${it.value}" }
        "${t.habit};${t.goal}${t.oldGoals.entries.joinToString("") { ",${it.key}:${it.value}" }};$days;${t.name.replace('\n', ' ')}"
    }).joinToString("\n")

    companion object {
        /** Null if the text is not a valid save. */
        fun load(saved: String): Tallies? = runCatching {
            val lines = saved.split("\n")
            fun parts(s: String) = s.split(",").filter { it.isNotEmpty() }.map { it.split(":") }
            Tallies().apply {
                for (line in lines.drop(1)) {
                    val (habit, goal, days, name) = line.split(";", limit = 4)
                    val map = HashMap<Long, Int>()
                    for ((day, count) in parts(days)) map[day.toLong()] = count.toInt()
                    val tracker = Tracker(name, habit.toBooleanStrict(), goal.substringBefore(',').toInt(), map)
                    for ((day, old) in parts(goal.substringAfter(',', ""))) tracker.oldGoals[day.toLong()] = old.toInt()
                    add(tracker)
                }
                for ((index, day, change) in parts(lines[0])) {
                    undo += Entry(index.toInt().also { require(it in trackers.indices) }, day.toLong(), change.toInt())
                }
            }
        }.getOrNull()
    }
}
