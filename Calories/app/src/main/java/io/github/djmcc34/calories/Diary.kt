package io.github.djmcc34.calories

const val MAX_FOODS = 9

/** [day] is the local calendar date it was added, as an epoch day, and never changes. */
class Entry(val day: Long, var kcal: Int, var name: String = "")

class Food(val kcal: Int, val name: String)

/** Everything the user has logged. Plain Kotlin, so it can be unit tested. */
class Diary {
    private val entries = ArrayList<Entry>()
    val foods = ArrayList<Food>()
    /** 0 for no goal. */
    var goal = 0

    fun add(day: Long, kcal: Int, name: String = "") {
        entries += Entry(day, kcal, name)
    }

    fun delete(entry: Entry) {
        entries -= entry
    }

    /** Newest first. */
    fun on(day: Long) = entries.filter { it.day == day }.reversed()

    fun total(day: Long) = on(day).sumOf { it.kcal }

    /** Every day with an entry, newest first. */
    fun days() = entries.map { it.day }.distinct().sortedDescending()

    /** One line each, name last. Tabs separate, so they and line breaks can't stay in names. */
    fun save() = buildList {
        add("G\t$goal")
        foods.mapTo(this) { "F\t${it.kcal}\t${clean(it.name)}" }
        entries.mapTo(this) { "E\t${it.day}\t${it.kcal}\t${clean(it.name)}" }
    }.joinToString("\n")

    private fun clean(name: String) = name.replace('\t', ' ').replace('\n', ' ')

    companion object {
        /** Null if the text is not a valid save. */
        fun load(saved: String): Diary? = runCatching {
            Diary().apply {
                for (line in saved.split("\n")) {
                    val f = line.split("\t")
                    when (f[0]) {
                        "G" -> goal = f[1].toInt()
                        "F" -> foods += Food(f[1].toInt(), f[2])
                        "E" -> add(f[1].toLong(), f[2].toInt(), f[3])
                        else -> error("Unknown line")
                    }
                }
            }
        }.getOrNull()
    }
}
