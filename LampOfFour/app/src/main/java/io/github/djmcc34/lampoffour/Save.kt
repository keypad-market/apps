package io.github.djmcc34.lampoffour

/** Raise it when a change in the code makes old runs go another way. Changes in the tables are noticed by themselves. */
private const val RULES = 1
const val TOP_LEVEL = 5
const val TWICE = 2

/** What it costs to get from [level] to the next one. */
fun price(level: Int) = 4 + 4 * level

/** The eight between the runs. */
class Roster(size: Int) {
    val tough = IntArray(size)
    val skilled = IntArray(size)
    val embers = IntArray(size)
    var wins = 0
    var runs = 0
    var deepest = 0 // the deepest Lampworks that is open
    var learned = false

    fun level(i: Int) = 1 + tough[i] + skilled[i]
    /** Each of the two can be chosen [TWICE] times. */
    fun canRise(i: Int) = level(i) < TOP_LEVEL && embers[i] >= price(level(i))

    fun rise(i: Int, skill: Boolean) {
        embers[i] -= price(level(i))
        if (skill) skilled[i]++ else tough[i]++
    }

    fun finish(party: List<Int>, found: Int, won: Boolean, depth: Int, lesson: Boolean) {
        if (!lesson || !learned) for (i in party) embers[i] += found // the lesson pays once
        if (lesson) { learned = true; return }
        runs++
        if (won) { wins++; deepest = maxOf(deepest, depth + 1) }
    }

    fun encode() = "1;$wins;$runs;$deepest;$learned;" + tough.indices.joinToString(",") { "${tough[it]}:${skilled[it]}:${embers[it]}" }

    companion object {
        fun decode(text: String?, size: Int): Roster {
            val roster = Roster(size)
            val p = text?.split(';') ?: return roster
            if (p[0] != "1") return roster
            roster.wins = p[1].toInt()
            roster.runs = p[2].toInt()
            roster.deepest = p[3].toInt()
            roster.learned = p[4].toBoolean()
            p[5].split(',').forEachIndexed { i, s -> s.split(':').map(String::toInt).let { if (i < size) { roster.tough[i] = it[0]; roster.skilled[i] = it[1]; roster.embers[i] = it[2] } } }
            return roster
        }
    }
}

/** A run as its seed, its party and every choice. [party] has the numbers of the classes. */
class SavedRun(val seed: Long, val depth: Int, val lesson: Boolean, val members: List<Member>, val choices: List<Int>) {
    fun encode(rules: Int) = "1;$rules;$seed;$depth;$lesson;" + members.joinToString(",") { "${it.kind}:${it.tough}:${it.skilled}" } + ";" + choices.joinToString(",")

    /** Plays it again up to where it was. */
    fun replay(tables: Tables) = Game(tables, seed, members, depth, lesson).also { game -> choices.forEach(game::choose) }

    companion object {
        /** Null when there is none, or when the [rules] have changed since. shortcut: such a run ends early; save the whole state when a rules update is due. */
        fun decode(text: String?, rules: Int?): SavedRun? {
            val p = text?.split(';') ?: return null
            if (p[0] != "1" || rules != null && p[1].toInt() != rules) return null
            return SavedRun(p[2].toLong(), p[3].toInt(), p[4].toBoolean(), p[5].split(',').map { m -> m.split(':').map(String::toInt).let { Member(it[0], it[1], it[2]) } },
                p[6].split(',').filter { it.isNotEmpty() }.map(String::toInt))
        }
    }
}

/** A number for the rules and tables as they are now. The words may change, the numbers and the order not. */
fun rulesOf(tables: Tables): Int {
    val all = StringBuilder("$RULES")
    tables.classes.forEach { all.append(it.id).append(it.health).append(it.strike) }
    tables.foes.forEach { f -> all.append(f.tier).append(f.least).append(f.most).append(f.health).append(f.armor); f.deeds.forEach { all.append(it.kind).append(it.much) } }
    tables.things.forEach { all.append(it.id) }
    tables.shapes.forEach { all.append(it.cells) }
    tables.contents.forEach { all.append(it) }
    tables.events.forEach { e -> e.choices.forEach { all.append(it.good).append(it.roll).append(it.then.effects).append(it.otherwise.effects) } }
    return all.toString().hashCode()
}
