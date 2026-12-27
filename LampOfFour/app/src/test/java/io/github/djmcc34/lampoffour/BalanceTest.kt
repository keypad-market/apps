package io.github.djmcc34.lampoffour

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.stream.IntStream

/** How the game plays, by bots. LAMP_RUNS=4000 gives exact numbers, in build/balance.txt; the usual few hundred only catch what is broken. */
class BalanceTest {
    private val runs = System.getenv("LAMP_RUNS")?.toInt() ?: 400
    private val report = StringBuilder()

    private class One(val party: List<Int>, val won: Boolean, val game: Game, val bot: Bot)

    private fun parties() = (0..7).flatMap { a -> (a + 1..7).flatMap { b -> (b + 1..7).flatMap { c -> (c + 1..7).map { d -> listOf(a, b, c, d) } } } }

    private fun play(name: String, depth: Int = 0, level: Int = 0, n: Int = runs, bot: (Long) -> Bot): Double {
        val all = parties()
        val games = arrayOfNulls<One>(n)
        IntStream.range(0, n).parallel().forEach { i ->
            val b = bot(i.toLong())
            val party = all[i % all.size]
            val g = b.play(newGame(1000L + i, party, depth, level))
            games[i] = One(party, g.phase == Phase.WON, g, b)
        }
        val list = games.map { it!! }
        val won = list.count { it.won } * 100.0 / n
        report.appendLine("$name, depth $depth, level ${level + 1}: won %.1f%% of $n".format(won))
        fun mean(f: (One) -> Number) = list.map { f(it).toDouble() }.average()
        report.appendLine("  rooms %.1f, fights %.1f, rounds a fight %.1f, longest %d, choices %.0f, oil at the end %.1f, last room reached %.0f%%, embers %.1f".format(mean { it.game.dungeon.rooms.size }, mean { it.game.fights },
            list.sumOf { it.bot.rounds }.toDouble() / list.sumOf { it.game.fights }, list.maxOf { it.bot.worst }, mean { it.game.choices.size }, mean { it.game.party.oil },
            list.count { o -> o.game.dungeon.rooms.any { it.content == "last" } } * 100.0 / n, mean { it.game.embers }))
        report.appendLine("  by class: " + TABLES.classes.indices.joinToString { c -> "${TABLES.classes[c].name} %.0f".format(list.filter { c in it.party }.let { l -> l.count { it.won } * 100.0 / l.size }) })
        val used = HashMap<String, Int>()
        list.forEach { it.bot.used.forEach { (k, v) -> used.merge(k, v, Int::plus) } }
        report.appendLine("  moves for each run: " + used.entries.sortedByDescending { it.value }.joinToString { "${it.key} %.1f".format(it.value.toDouble() / n) })
        val geared = TABLES.gear.map { g -> val l = list.filter { o -> o.game.party.heroes.any { it.gear == g } }; "${TABLES.things[g].id} %.0f (%d)".format(l.count { it.won } * 100.0 / maxOf(1, l.size), l.size) }
        report.appendLine("  won with gear: ${geared.joinToString()}")
        val keepers = TABLES.foes.filter { it.tier == 4 }.map { k -> val l = list.filter { o -> o.game.log.any { it == k.greeting } }; "${k.name} %.0f of %d".format(l.count { it.won } * 100.0 / maxOf(1, l.size), l.size) }
        report.appendLine("  won against: ${keepers.joinToString()}")
        val fell = list.filter { !it.won }.groupingBy { o -> o.game.log.last { line -> TABLES.foes.any { it.greeting == line } }.let { l -> TABLES.foes.first { it.greeting == l }.name } }.eachCount()
        report.appendLine("  lost to: " + fell.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" })
        return won
    }

    @Test
    fun choicesMatter() {
        val random = play("random") { RandomBot(it) }
        val simple = play("simple") { SimpleBot(it) }
        val careful = play("careful") { CarefulBot(it) }
        if (System.getenv("LAMP_RUNS") != null) for (d in (System.getenv("LAMP_DEPTHS") ?: "1,2,3,4").split(',').map(String::toInt)) play("careful", d, d) { CarefulBot(it) }
        File("build/balance.txt").writeText(report.toString())
        assertTrue(report.toString(), random < 3 && simple in 8.0..23.0 && careful in 30.0..52.0)
    }
}
