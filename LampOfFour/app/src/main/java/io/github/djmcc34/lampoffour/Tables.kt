package io.github.djmcc34.lampoffour

/** Always the same numbers for the same seed, in every version of Kotlin and Android. (SplitMix64) */
class Rng(private var state: Long) {
    fun below(n: Int): Int {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return ((z xor (z ushr 31)) ushr 1).rem(n.toLong()).toInt()
    }

    fun die() = 1 + below(6)
}

class HeroClass(val id: String, val name: String, val health: Int, val strike: Int, val own: String, val about: String)

/** One thing that a foe can do: its letter and how much. */
class Deed(val kind: Char, val much: Int)
class FoeKind(val name: String, val tier: Int, val least: Int, val most: Int, val health: Int, val armor: Int, val deeds: List<Deed>, val greeting: String)
class Thing(val id: String, val name: String, val about: String) { val isGear get() = id.endsWith("*") }
class Shape(val width: Int, val height: Int, val cells: List<Pair<Int, Int>>)
class Result(val effects: List<String>, val text: String)
class Choice(val label: String, val good: String, val roll: Int, val then: Result, val otherwise: Result)
class Event(val name: String, val text: String, val choices: List<Choice>)

/** Everything from the text files in assets. */
class Tables(read: (String) -> String) {
    val classes = rows(read("classes.txt")).map { HeroClass(it[0], it[1], it[2].toInt(), it[3].toInt(), it[4], it[5]) }
    val foes = rows(read("foes.txt")).map { r ->
        val (least, most) = r[2].split('-').map(String::toInt)
        FoeKind(r[0], r[1].toInt(), least, most, r[3].toInt(), r[4].toInt(), r[5].split(' ').map { Deed(it[0], it.drop(1).toIntOrNull() ?: 0) }, r[6])
    }
    val things = rows(read("items.txt")).map { Thing(it[0], it[1], it[2]) }
    val items = things.indices.filter { !things[it].isGear }
    val gear = things.indices.filter { things[it].isGear }

    /** By the roll of two dice, from 2. */
    val shapes: List<Shape>
    val contents: List<String>
    val events: List<Event>

    init {
        val lines = read("rooms.txt").lines().filter { it.isNotBlank() && !it.startsWith("# ") }
        shapes = lines.filter { "|" in it }.map { line ->
            val drawing = line.substringAfter('|').trim().split('/')
            Shape(drawing.maxOf { it.length }, drawing.size, drawing.flatMapIndexed { y, row -> row.indices.filter { row[it] == '#' }.map { it to y } })
        }
        contents = lines.filter { "|" !in it }.map { it.substringAfter(' ').trim() }
        events = read("events.txt").split("\n# ").drop(3).map { block ->
            val own = block.trim().lines()
            Event(own[0], own[1], own.drop(2).filter { it.startsWith(">") }.map { line ->
                val p = line.drop(1).split('|').map { it.trim() }
                fun result(s: String) = Result(s.substringBefore(':').trim().split(' '), s.substringAfter(':').trim())
                Choice(p[0], p[1], p[2].toInt(), result(p[3]), result(p[4]))
            })
        }
    }

    private fun rows(text: String) = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line -> line.split('|').map { it.trim() } }

    fun thing(id: String) = things.indexOfFirst { it.id == id }
}
