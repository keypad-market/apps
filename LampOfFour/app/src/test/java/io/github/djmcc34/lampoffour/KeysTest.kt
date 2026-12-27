package io.github.djmcc34.lampoffour

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Writes build/keys.txt: a whole run of the careful bot as key presses for the phone, one line for each choice, to look at every screen of a run.
 * LAMP_KEYS="number of the run;depth;class:tough:skilled,...", all of which are all on the phone's screens. It knows how GameView moves its cursor.
 */
class KeysTest {
    @Test
    fun keys() {
        val wanted = System.getenv("LAMP_KEYS")
        assumeTrue(wanted != null)
        val parts = wanted!!.split(';')
        val (seed, depth, members) = parts
        val g = Game(TABLES, seed.toLong(), members.split(',').map { m -> m.split(':').map(String::toInt).let { Member(it[0], it[1], it[2]) } }, depth.toInt())
        val bot = CarefulBot(g.seed)
        // When the phone went another way: "43:0" is the bot's first 43 choices, and then number 0. The keys start after that.
        parts.getOrNull(3)?.split(':')?.map(String::toInt)?.let { (many, then) -> repeat(many) { g.choose(bot.pick(g)) }; g.choose(then) }
        val out = StringBuilder()
        var die = 0
        fun best() = g.fight!!.dice.let { d -> d.indices.maxByOrNull { d[it] }!! }
        while (g.options.isNotEmpty()) {
            val i = bot.pick(g)
            val o = g.options[i]
            val keys = ArrayList<Int>()
            val f = g.fight
            if (f != null) {
                val a = o.act!!
                if (a.move < FLEE) while (f.dice[die] != a.die) { keys += 22; do die = (die + 1) % 4 while (f.dice[die] == 0) }
                val lines = listOf(STRIKE, GUARD, OWN) + f.party.bag.distinct().map { ITEM + it }.filter { m -> g.options.any { it.act!!.move == m } }
                repeat(lines.indexOf(a.move)) { keys += 20 }
                keys += 23
                val same = g.options.indices.filter { n -> g.options[n].act!!.let { it.move == a.move && (it.die == f.dice[die] || a.move >= FLEE) } }
                if (same.size > 1) {
                    val isHeal = a.move == OWN && f.party.heroes[f.actor].kind.id == "mender" || a.move >= ITEM && TABLES.things[a.move - ITEM].id in listOf("bandage", "tonic")
                    val start = if (isHeal) same.indices.maxByOrNull { val h = g.options[same[it]].act!!.target; g.mostHealth(h) - g.party.health[h] }!! else 0
                    repeat(Math.floorMod(same.indexOf(i) - start, same.size)) { keys += 20 }
                    keys += 23
                }
            } else if (g.phase == Phase.EXPLORE && o.kind == 'D') { keys += intArrayOf(19, 22, 20, 21)[o.number]; keys += 23 }
            else if (g.phase == Phase.EXPLORE) {
                val healing = g.options.filter { it.kind == 'I' || it.kind == 'B' }
                val places = g.options.filter { it.kind == 'S' }
                keys += 82
                if (o.kind == 'S' && healing.isNotEmpty()) keys += 20
                keys += 23
                repeat((if (o.kind == 'S') places else healing).indexOf(o)) { keys += 20 }
                keys += 23
            } else {
                val start = if (g.phase == Phase.GEAR) g.party.heroes.indexOfFirst { it.gear < 0 }.coerceAtLeast(0) else 0
                repeat(Math.floorMod(i - start, g.options.size)) { keys += 20 }
                keys += 23
            }
            val round = f?.round
            g.choose(i)
            g.fight?.let { now ->
                val fresh = f == null || now.round != round
                if (fresh) keys += -23 // the text that has to be read, after a picture
                if (fresh || now.dice[die] == 0) die = best()
            }
            out.appendLine("${g.phase} ${keys.joinToString(" ")}")
        }
        File("build/keys.txt").writeText(out.toString())
    }
}
