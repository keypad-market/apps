package io.github.djmcc34.lampoffour

import java.io.File
import kotlin.random.Random

val TABLES = Tables { File("src/main/assets/$it").readText() }

fun newGame(seed: Long, party: List<Int>, depth: Int = 0, level: Int = 0) = Game(TABLES, seed, party.map { Member(it, level / 2, level - level / 2) }, depth)

/** Plays a run to its end. */
abstract class Bot(seed: Long) {
    protected val luck = Random(seed)
    abstract fun pick(g: Game): Int

    var worst = 0 // the longest fight, in rounds
    var rounds = 0
    val used = HashMap<String, Int>()

    fun play(g: Game): Game {
        while (g.options.isNotEmpty()) {
            check(g.choices.size < 5000) { "endless: ${g.seed}" }
            val i = pick(g)
            g.options[i].act?.let { a ->
                val f = g.fight!!
                val name = when (a.move) { STRIKE -> "strike"; GUARD -> "guard"; OWN -> f.party.heroes[f.actor].kind.own; FLEE -> "flee"; else -> TABLES.things[a.move - ITEM].id }
                used.merge(name, 1, Int::plus)
                val before = f.round
                g.choose(i)
                if (f.round != before || f.over) rounds++
                worst = maxOf(worst, f.round)
            } ?: g.choose(i)
        }
        return g
    }

    /** The first step to the nearest door that nobody has opened, or to the last room when [last]. */
    protected fun step(g: Game, last: Boolean, good: (Door) -> Int = { 0 }): Int {
        val rooms = g.dungeon.rooms
        val first = IntArray(rooms.size) { -1 }
        val far = IntArray(rooms.size) { -1 }
        far[g.room] = 0
        val queue = ArrayDeque(listOf(g.room))
        var best = -1
        var bestScore = Int.MIN_VALUE
        while (queue.isNotEmpty()) {
            val r = queue.removeFirst()
            rooms[r].doors.forEachIndexed { side, d ->
                if (d == null) return@forEachIndexed
                val start = if (r == g.room) side else first[r]
                if (d.to < 0) {
                    val score = good(d) * 10 - far[r]
                    if (!last && score > bestScore) { bestScore = score; best = start }
                } else if (far[d.to] < 0) {
                    first[d.to] = start
                    far[d.to] = far[r] + 1
                    if (rooms[d.to].content == "last") { if (last && best < 0) best = start } else if (rooms[d.to].done || rooms[d.to].content == "fight") queue += d.to
                }
            }
        }
        return g.options.indexOfFirst { it.kind == 'D' && it.number == best }
    }
}

class RandomBot(seed: Long) : Bot(seed) {
    override fun pick(g: Game): Int {
        if (g.phase == Phase.EXPLORE && luck.nextInt(4) > 0) return step(g, false).takeIf { it >= 0 } ?: step(g, true).takeIf { it >= 0 } ?: luck.nextInt(g.options.size)
        return luck.nextInt(g.options.size)
    }
}

/** Somebody with rules of thumb who never thinks ahead: own move with the smallest die that
 * works, else the best die for a blow at the weakest foe. */
open class SimpleBot(seed: Long) : Bot(seed) {
    override fun pick(g: Game): Int {
        val options = g.options
        when (g.phase) {
            Phase.EXPLORE -> {
                for (h in 0..3) if (g.party.health[h] * 2 <= g.mostHealth(h)) {
                    val name = g.party.heroes[h].kind.name
                    val i = options.indexOfFirst { (it.kind == 'I' || it.kind == 'B') && it.label.endsWith(name) }
                    if (i >= 0) return i
                }
                if (g.party.oil <= 4) options.indexOfFirst { it.label.startsWith("Oil") }.let { if (it >= 0) return it }
                return step(g, true).takeIf { it >= 0 } ?: step(g, false)
            }
            Phase.FIGHT -> {
                val f = g.fight!!
                val dice = f.dice.filter { it > 0 }.sorted()
                if (f.foes.any { it.kind.tier == 4 }) options.indexOfFirst { val m = it.act!!.move; m >= ITEM && TABLES.things[m - ITEM].id in listOf("tonic", "fire", "bandage") }.let { if (it >= 0) return it }
                val weak = f.foes.indices.minByOrNull { f.foes[it].health }!!
                fun act(move: Int, die: Int, target: Int = -1) = options.indexOfFirst { it.act!!.move == move && it.act!!.die == die && (target < 0 || it.act!!.target == target) }
                if (f.foes.sumOf { foe -> foe.plans.filter { it.target == f.actor }.sumOf { f.power(foe, it) } } >= f.party.health[f.actor]) return act(GUARD, dice.last())
                val own = when (f.party.heroes[f.actor].kind.id) {
                    "smith" -> dice.firstOrNull { it >= 5 }?.let { act(OWN, it, weak) } ?: -1
                    "door" -> if (f.foes.size > 1) act(OWN, dice.last()) else -1
                    "wick" -> if (f.foes.size > 1) act(OWN, dice.last()) else -1
                    "mender" -> (0..3).minByOrNull { f.party.health[it] }!!.let { if (f.most(it) - f.party.health[it] >= 4) act(OWN, dice.last(), it) else -1 }
                    "sling" -> dice.firstOrNull { it % 2 == 1 }?.let { act(OWN, it, weak) } ?: -1
                    "lock" -> if (dice.first() <= 2) act(OWN, dice.first(), weak) else -1
                    "ring" -> if (dice.first() <= 2) act(OWN, dice.first()) else -1
                    else -> dice.firstOrNull { it in 2..3 }?.let { act(OWN, it, weak) } ?: -1
                }
                if (own >= 0) return own
                return if (f.strikeOf(f.actor, dice.last()) > f.foes[weak].armor) act(STRIKE, dice.last(), weak) else act(GUARD, dice.last())
            }
            Phase.LAST -> return 0
            Phase.GEAR -> return g.party.heroes.indexOfFirst { it.gear < 0 }.let { if (it < 0) 4 else it }
            Phase.QUIET -> return if (g.party.oil <= 4) 1 else 0
            Phase.EVENT -> return g.event!!.choices.indexOfFirst { c -> g.party.heroes.any { it.kind.id == c.good } }.takeIf { it >= 0 } ?: luck.nextInt(options.size)
            Phase.CHEST -> return 0
            else -> return luck.nextInt(options.size)
        }
    }
}

/** Somebody who thinks a round ahead, heals in time and knows the party. */
open class CarefulBot(seed: Long) : Bot(seed) {
    override fun pick(g: Game): Int {
        val options = g.options
        val p = g.party
        val missing = (0..3).sumOf { g.mostHealth(it) - p.health[it] }
        fun has(id: String) = p.heroes.any { it.kind.id == id }
        return when (g.phase) {
            Phase.EXPLORE -> {
                val lastSeen = g.dungeon.rooms.any { it.content == "last" }
                for (h in 0..3) if (g.mostHealth(h) - p.health[h] >= if (lastSeen) 3 else 5) {
                    val i = options.indexOfFirst { (it.kind == 'I' || it.kind == 'B') && it.label.endsWith(p.heroes[h].kind.name) }
                    if (i >= 0) return i
                }
                if (p.oil <= 6) options.indexOfFirst { it.label.startsWith("Oil") }.let { if (it >= 0) return it }
                order(g)?.let { return it }
                if (lastSeen) return step(g, true)
                val look: (Door) -> Int = if (g.seesBehindDoors) { d -> when (d.inside) { "quiet" -> if (missing > 8) 4 else 1; "chest" -> 3; "event" -> 2; "empty" -> 1; else -> if (missing > 10) -2 else 1 } } else { _ -> 0 }
                step(g, false, look)
            }
            Phase.FIGHT -> plan(g.fight!!)
            Phase.EVENT -> g.event!!.choices.indices.maxByOrNull { i ->
                val c = g.event!!.choices[i]
                val chance = if (c.roll == 0) 1.0 else ((if (has(c.good)) 9 else 7) - c.roll).coerceIn(0, 6) / 6.0
                chance * worth(c.then, missing, p.oil) + (1 - chance) * worth(c.otherwise, missing, p.oil)
            }!!
            Phase.QUIET -> if (missing >= 9) 0 else if (p.oil <= 5) 1 else if (options.size > 2 && p.herbs <= 2) 2 else if (missing > 3) 0 else 1
            Phase.GEAR -> gear(g)
            Phase.BAG -> p.bag.indices.minByOrNull { listOf("fire", "tonic", "bandage", "chalk", "salt", "oil", "smoke").reversed().indexOf(TABLES.things[p.bag[it]].id) }!!
            else -> 0
        }
    }

    private fun worth(r: Result, missing: Int, oil: Int) = r.effects.sumOf { e ->
        val word = e.trimEnd { it.isDigit() || it == '+' || it == '-' }
        val n = e.drop(word.length).toIntOrNull() ?: 0
        when (word) {
            "oil" -> n * if (oil < 6) 1.2 else 0.5
            "heal" -> minOf(n * 4, missing) * 0.9
            "mend" -> missing * 0.35
            "hurt" -> -n * 1.0
            "hurtall" -> -n * 4.0
            "item" -> 3.5
            "gear" -> 5.0
            "ember" -> n * 0.8
            "fight" -> -5.0
            else -> 0.0
        }
    }

    private val front = listOf("door", "smith", "lock", "ring", "survey", "mender", "wick", "sling")

    private fun order(g: Game): Int? {
        val best = (0..3).sortedBy { front.indexOf(g.party.heroes[it].kind.id) - if (g.party.health[it] <= 3) -10 else 0 }
        for (want in 2..3) if (best.indexOf(want) < 2) {
            val back = (0..1).first { best.indexOf(it) >= 2 }
            return g.options.indexOfFirst { it.kind == 'S' && it.number == back * 4 + want }
        }
        return null
    }

    private fun gear(g: Game): Int {
        val liking = when (TABLES.things[g.foundGear].id) {
            "pick*" -> listOf("smith", "sling", "lock", "ring")
            "spear*" -> listOf("survey", "ring", "wick", "mender", "smith")
            "coat*", "boots*" -> listOf("door", "smith", "lock", "ring")
            "thorn*" -> listOf("smith", "sling", "lock")
            "mirror*" -> listOf("door", "smith")
            "gloves*" -> listOf("lock", "sling", "wick", "door", "mender")
            else -> listOf("sling", "ring", "survey", "door", "smith")
        }
        return (0..3).filter { g.party.heroes[it].gear < 0 }.minByOrNull { liking.indexOf(g.party.heroes[it].kind.id).let { i -> if (i < 0) 9 else i } } ?: 4
    }

    // === SECTION: A round ahead ===

    private fun score(f: Fight): Double {
        if (f.lost) return -1000.0
        var s = 0.0
        for (i in 0..3) s += if (f.party.health[i] <= 0) -7.0 else minOf(f.party.health[i], 5) * 1.3 + maxOf(0, f.party.health[i] - 5) * 0.8
        for (foe in f.foes) s -= foe.health * (1.0 + foe.armor * 0.3) * (if (foe.kind.tier == 4) 0.75 else 0.9) + 3.0
        val boss = f.foes.any { it.kind.tier == 4 }
        s += f.party.oil * 0.35 + f.party.herbs * (if (boss) 0.8 else 2.2) + f.party.bag.size * if (boss) 1.0 else 3.6
        return s
    }

    /** Only the sensible ones: the foe that is nearly gone or the most dangerous one. */
    private fun sensible(f: Fight, acts: List<Act>): List<Int> {
        val weak = f.foes.indices.minByOrNull { f.foes[it].health + f.foes[it].armor } ?: -1
        val bad = f.foes.indices.maxByOrNull { i -> f.foes[i].plans.sumOf { f.power(f.foes[i], it) * if (it.kind == 'A') 3 else 1 } - f.foes[i].health / 3 } ?: -1
        return acts.indices.filter { i ->
            val a = acts[i]
            when {
                a.move == FLEE -> false
                a.move >= ITEM && TABLES.things[a.move - ITEM].id in listOf("oil", "smoke") -> false
                a.target < 0 || a.move == OWN && f.party.heroes[f.actor].kind.id == "mender" || a.move >= ITEM && TABLES.things[a.move - ITEM].id != "salt" -> true
                else -> a.target == weak || a.target == bad
            }
        }
    }

    private fun plan(f: Fight): Int {
        val acts = f.acts()
        val round = f.round
        fun best(now: Fight, depth: Int): Double {
            if (now.over || now.round != round) return score(now)
            val all = now.acts()
            return sensible(now, all).maxOf { i -> val next = now.copy(Rng(7)); next.act(all[i]); best(next, depth + 1) }
        }
        return sensible(f, acts).maxByOrNull { i -> val next = f.copy(Rng(7)); next.act(acts[i]); best(next, 1) }!!
    }
}
