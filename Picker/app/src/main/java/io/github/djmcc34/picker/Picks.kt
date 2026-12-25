package io.github.djmcc34.picker

import kotlin.random.Random

val SIDES = listOf(4, 6, 8, 10, 12, 20)
const val MAX_DICE = 6
const val MAX_NUMBER = 999_999

fun rollDice(count: Int, sides: Int, random: Random = Random.Default) = List(count) { random.nextInt(1, sides + 1) }

/** Both ends included, in either order. */
fun numberBetween(a: Int, b: Int, random: Random = Random.Default) = random.nextInt(minOf(a, b), maxOf(a, b) + 1)

class Choice(val name: String, var picked: Boolean = false)

class PickList(var name: String) {
    val choices = ArrayList<Choice>()
    var noRepeat = false

    val left get() = choices.count { !it.picked }

    /** Null if the list is empty, or if nothing may repeat and everything was picked. */
    fun pick(random: Random = Random.Default): String? {
        val choice = choices.filter { !noRepeat || !it.picked }.randomOrNull(random) ?: return null
        if (noRepeat) choice.picked = true
        return choice.name
    }

    fun startOver() = choices.forEach { it.picked = false }
}

/** One line per entry, marked by its first letter. The last is a fixed word, as preferences spoil trailing line breaks. */
fun save(lists: List<PickList>) = buildList {
    for (list in lists) {
        add("L${if (list.noRepeat) 1 else 0}${list.name}")
        for (c in list.choices) add("C${if (c.picked) 1 else 0}${c.name}")
    }
    add("end")
}.joinToString("\n")

/** Null if the text is not a valid save. */
fun load(saved: String): ArrayList<PickList>? = runCatching {
    val lines = saved.split("\n")
    require(lines.last() == "end")
    val lists = ArrayList<PickList>()
    for (line in lines.dropLast(1)) {
        val flag = line[1] == '1'
        val name = line.substring(2)
        when (line[0]) {
            'L' -> lists += PickList(name).apply { noRepeat = flag }
            'C' -> lists.last().choices += Choice(name, flag)
            else -> error("unknown line")
        }
    }
    lists
}.getOrNull()
