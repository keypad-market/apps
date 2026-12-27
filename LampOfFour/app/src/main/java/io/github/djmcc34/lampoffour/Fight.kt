package io.github.djmcc34.lampoffour

/** Somebody of the party. [tough] and [skilled] are the levels they chose. */
class Hero(val kind: HeroClass, val tough: Int, val skilled: Int) {
    var gear = -1
    val level get() = 1 + tough + skilled
}

/** Something to do with a die. [move] is one of the constants below. */
class Act(val die: Int, val move: Int, val target: Int)

const val STRIKE = 0
const val GUARD = 1
const val OWN = 2
const val FLEE = 3
const val ITEM = 10 // and the number of the thing
const val LONG = 7 // from this round on, every blow is harder than in the round before

class Foe(val kind: FoeKind, var health: Int) {
    var armor = kind.armor
    var wound = false // its next blow does 3 more
    var marked = 0
    var weaker = 0
    var asleep = false
    val plans = ArrayList<Plan>(2)

    fun copy() = Foe(kind, health).also { it.armor = armor; it.wound = wound; it.marked = marked; it.weaker = weaker; it.asleep = asleep; it.plans += plans }
}

/** What a foe is going to do: [target] is a hero, or -1. */
class Plan(val kind: Char, val much: Int, val target: Int)

/** What the party has with it. The fight changes it directly. */
class Party(val heroes: List<Hero>, val health: IntArray, var oil: Int, var herbs: Int, val bag: ArrayList<Int>) {
    fun copy() = Party(heroes, health.copyOf(), oil, herbs, ArrayList(bag))
}

class Fight(private val tables: Tables, val party: Party, val foes: ArrayList<Foe>, private val depth: Int, private var rng: Rng, private val say: (String) -> Unit) {
    val dice = IntArray(4) // 0 for a die that is used up
    val block = IntArray(4)
    var actor = -1
    var round = 0
    var softer = 0 // how much weaker all blows are this round
    var fled = false
    private var dimmed = false
    private val coatUsed = BooleanArray(4)

    val won get() = foes.isEmpty()
    val lost get() = party.health.all { it <= 0 }
    val over get() = won || lost || fled

    fun copy(other: Rng) = Fight(tables, party.copy(), ArrayList(foes.map { it.copy() }), depth, other) { }.also {
        dice.copyInto(it.dice); block.copyInto(it.block); coatUsed.copyInto(it.coatUsed)
        it.actor = actor; it.round = round; it.softer = softer; it.fled = fled; it.dimmed = dimmed
    }

    private fun has(hero: Int, id: String) = party.heroes[hero].gear.let { it >= 0 && tables.things[it].id == "$id*" }
    private fun isFront(hero: Int) = hero < 2 || party.health[0] <= 0 && party.health[1] <= 0
    private fun own(hero: Int) = party.heroes[hero].skilled + if (has(hero, "gloves")) 1 else 0
    fun name(hero: Int) = party.heroes[hero].kind.name

    // === SECTION: A round ===

    fun start() {
        round++
        softer = 0
        block.fill(0)
        coatUsed.fill(false)
        for (foe in foes) {
            foe.marked = 0
            foe.weaker = 0
            foe.asleep = false
            foe.plans.clear()
            repeat(if (foe.kind.tier >= 4 && foe.health * 2 <= foe.kind.health) 2 else 1) { foe.plans += plan(foe) }
        }
        for (i in 0..3) dice[i] = if (party.health[i] > 0) rng.die() else 0
        if (dimmed) {
            dimmed = false
            dice[dice.indices.maxByOrNull { dice[it] }!!] = 1
            say("The dark turns one die to a 1.")
        }
        if (round == LONG) say("The dark closes in. From now on every round hits harder.")
        actor = -1
        advance()
    }

    private fun plan(foe: Foe): Plan {
        var deed = foe.kind.deeds[rng.below(foe.kind.deeds.size)]
        if (deed.kind == 'W' && foe.wound || deed.kind == 'C' && foes.size >= 4 || deed.kind == 'O' && party.oil == 0 || deed.kind == 'H' && foes.none { it.health < healthOf(it.kind) })
            deed = foe.kind.deeds.first { it.kind in "FBRA" }
        val near = (0..3).filter { party.health[it] > 0 && isFront(it) }
        val alive = (0..3).filter { party.health[it] > 0 }
        val far = alive - near.toSet()
        val from = when (deed.kind) { 'F' -> near; 'B' -> far.ifEmpty { near }; 'R' -> alive; else -> emptyList() }
        return Plan(deed.kind, deed.much, if (from.isEmpty()) -1 else from[rng.below(from.size)])
    }

    fun healthOf(kind: FoeKind) = kind.health + if (kind.tier >= 4) depth * 6 else depth * kind.tier / 2 + depth

    /** What the blow of [plan] would do before any block. */
    fun power(foe: Foe, plan: Plan) =
        if (plan.kind !in "FBRA") plan.much
        else maxOf(0, plan.much + (if (isWoundUp(foe, plan)) 3 else 0) + (if (party.oil == 0) 1 else 0) + maxOf(0, round - LONG + 1) + (if (plan.kind == 'A') depth / 2 else depth) - softer - foe.weaker)

    /** Winding up counts for the next blow only, also when the foe does two things in a round. */
    private fun isWoundUp(foe: Foe, plan: Plan): Boolean {
        val first = foe.plans.indexOfFirst { it.kind in "FBRA" }
        return foe.plans[first] === plan && (foe.wound || foe.plans.take(first).any { it.kind == 'W' })
    }

    private fun advance() {
        do actor++ while (actor < 4 && (party.health[actor] <= 0 || dice.all { it == 0 }))
        if (actor < 4) return
        foesAct()
        if (!over) start()
    }

    private fun foesAct() {
        for (foe in ArrayList(foes)) {
            if (foe.asleep) { say("${foe.kind.name} rubs its eyes."); continue }
            for (plan in ArrayList(foe.plans)) {
                if (lost) return
                val much = power(foe, plan)
                when (plan.kind) {
                    'F', 'B', 'R' -> {
                        var target = plan.target
                        if (party.health[target] <= 0) target = (0..3).filter { party.health[it] > 0 }.let { it[rng.below(it.size)] }
                        say(hurt(target, much).let { "${foe.kind.name}: " + if (it == 0) "${name(target)} is not hurt." else if (party.health[target] == 0) "${name(target)} falls!" else "$it to ${name(target)}." })
                        foe.wound = false
                    }
                    'A' -> {
                        val all = (0..3).filter { party.health[it] > 0 }.mapNotNull { i -> hurt(i, much).let { if (party.health[i] == 0) "${name(i)} falls" else if (it == 0) null else "$it to ${name(i)}" } }
                        say("${foe.kind.name}: ${all.joinToString().ifEmpty { "nobody is hurt" }}.")
                        foe.wound = false
                    }
                    'O' -> { party.oil = maxOf(0, party.oil - plan.much); say("${foe.kind.name} drinks ${plan.much} oil.") }
                    'H' -> foes.minByOrNull { it.health - healthOf(it.kind) }?.let { it.health = minOf(healthOf(it.kind), it.health + plan.much); say("${foe.kind.name} heals ${it.kind.name}.") }
                    'W' -> { foe.wound = true; say("${foe.kind.name} winds up.") }
                    'D' -> { dimmed = true; say("${foe.kind.name} dims the light.") }
                    'C' -> if (foes.size < 4) { foes += Foe(foe.kind, foe.kind.health); say("Another ${foe.kind.name} comes.") }
                }
            }
        }
    }

    /** How much of it came through. */
    private fun hurt(hero: Int, much: Int): Int {
        val stopped = minOf(block[hero], much)
        block[hero] -= stopped
        var left = much - stopped
        if (left > 0 && has(hero, "coat") && !coatUsed[hero]) { left--; coatUsed[hero] = true }
        party.health[hero] = maxOf(0, party.health[hero] - left)
        return left
    }

    // === SECTION: What a hero can do ===

    private fun counts(hero: Int, die: Int) = if (round == 1 && die <= 2 && has(hero, "bell")) 4 else die

    fun strikeOf(hero: Int, die: Int): Int {
        val far = !isFront(hero) && party.heroes[hero].kind.id != "sling" && !has(hero, "spear")
        return maxOf(0, counts(hero, die) / 2 + party.heroes[hero].kind.strike + (if (has(hero, "pick") || has(hero, "spear")) 1 else 0) - if (far) 1 else 0)
    }

    fun guardOf(hero: Int, die: Int) = (counts(hero, die) + 1) / 2 + if (party.heroes[hero].kind.id == "door") 1 else 0

    /** Whether the own move of [hero] works with [die]. */
    private fun ownWorks(hero: Int, die: Int) = when (party.heroes[hero].kind.id) {
        "smith" -> die >= 5
        "wick" -> party.oil > 0
        "mender" -> party.herbs > 0
        "sling" -> die % 2 == 1
        "lock" -> die <= 2
        "survey" -> die >= 2
                else -> true
    }

    /** How strong the own move is: blow, block, healing, or how much weaker or harder. */
    fun ownOf(hero: Int, die: Int): Int {
        val more = own(hero)
        return when (party.heroes[hero].kind.id) {
            "smith" -> 3 + more
            "door" -> (die + 1) / 2 + more
            "wick" -> (die + 1) / 2 + 1 + more
            "mender" -> (die + 1) / 2 + 2 + more
            "sling" -> 1 + more
            "lock" -> 2 + more
            "ring" -> 1 + more
            else -> 1 + (more + 1) / 2
        }
    }

    fun acts(): List<Act> {
        val all = ArrayList<Act>()
        val left = dice.filter { it > 0 }.distinct().sortedDescending()
        for (die in left) {
            foes.indices.mapTo(all) { Act(die, STRIKE, it) }
            all += Act(die, GUARD, -1)
            if (ownWorks(actor, die)) when (party.heroes[actor].kind.id) {
                "smith", "sling", "lock", "survey" -> foes.indices.mapTo(all) { Act(die, OWN, it) }
                "mender" -> (0..3).filter { if (party.health[it] > 0) party.health[it] < most(it) else die == 6 }.mapTo(all) { Act(die, OWN, it) }
                else -> all += Act(die, OWN, -1)
            }
        }
        for (thing in party.bag.distinct()) when (tables.things[thing].id) {
            "oil", "smoke", "fire", "chalk" -> all += Act(left.last(), ITEM + thing, -1)
            "bandage" -> (0..3).filter { party.health[it] in 1 until most(it) }.mapTo(all) { Act(left.last(), ITEM + thing, it) }
            "tonic" -> (0..3).filter { party.health[it] <= 0 }.mapTo(all) { Act(left.last(), ITEM + thing, it) }
            "salt" -> foes.indices.mapTo(all) { Act(left.last(), ITEM + thing, it) }
        }
        if ((0 until actor).none { party.health[it] > 0 }) all += Act(left.last(), FLEE, -1)
        return all
    }

    fun most(hero: Int) = party.heroes[hero].let { it.kind.health + 2 * it.tough + if (has(hero, "boots")) 3 else 0 }

    fun act(a: Act) {
        val hero = actor
        val who = name(hero)
        dice[dice.indexOf(a.die)] = 0
        when (a.move) {
            STRIKE -> say("$who ${a.die}: ${hit(a.target, strikeOf(hero, a.die), has(hero, "thorn"))}")
            GUARD -> {
                val much = guardOf(hero, a.die)
                block[hero] += much
                if (has(hero, "mirror")) block[hero xor 1] += much
                say("$who ${a.die}: blocks $much.")
            }
            OWN -> own(hero, a)
            FLEE -> {
                party.oil = maxOf(0, party.oil - 1)
                val roll = rng.die()
                if (roll < 4) { say("You run, with a $roll: too slow."); foesAct() } else say("You run, with a $roll: away.")
                fled = !lost
                return
            }
            else -> use(a.move - ITEM, a.target)
        }
        if (!over) advance()
    }

    private fun own(hero: Int, a: Act) {
        val who = name(hero)
        val much = ownOf(hero, a.die)
        when (party.heroes[hero].kind.id) {
            "smith" -> { foes[a.target].armor = 0; say("$who ${a.die}, Break: ${hit(a.target, much, true)}") }
            "door" -> { for (i in 0..3) if (party.health[i] > 0) block[i] += much; say("$who ${a.die}, Hold: all block $much.") }
            "wick" -> { party.oil--; say("$who ${a.die}, Flare: $much to all."); for (i in foes.indices.reversed()) hit(i, much, false) }
            "mender" -> {
                party.herbs--
                party.health[a.target] = minOf(most(a.target), party.health[a.target] + much)
                say("$who ${a.die}, Bind: $much for ${name(a.target)}.")
            }
            "sling" -> { foes[a.target].weaker++; say("$who ${a.die}, Trick: ${hit(a.target, much, true)}") }
            "lock" -> say("$who ${a.die}, Slip: ${hit(a.target, much, true)}")
            "ring" -> {
                for (i in 0..3) if (dice[i] > 0) dice[i] = rng.die()
                softer += much
                say("$who ${a.die}, Toll: new dice, all blows $much weaker.")
            }
            "survey" -> { val foe = foes[a.target]; say("$who ${a.die}, Point: ${hit(a.target, 1 + own(hero) / 2, true)}"); foe.marked += much }
        }
    }

    private fun use(thing: Int, target: Int) {
        party.bag.remove(thing)
        val t = tables.things[thing]
        when (t.id) {
            "oil" -> party.oil = minOf(MOST_OIL, party.oil + 4)
            "bandage" -> party.health[target] = minOf(most(target), party.health[target] + 4)
            "tonic" -> party.health[target] = minOf(most(target), 4)
            "smoke" -> fled = true
            "fire" -> for (i in foes.indices.reversed()) hit(i, 3, true)
            "chalk" -> for (i in 0..3) if (dice[i] > 0) dice[i] = 5
            "salt" -> foes[target].asleep = true
        }
        say("${t.name}!")
    }

    private fun harm(foe: Foe, raw: Int, through: Boolean) = if (raw <= 0) 0 else maxOf(0, raw + foe.marked - if (through) 0 else foe.armor)

    /** What [a] would do to [foe], or -1 when it isn't a blow. */
    fun expected(a: Act, foe: Foe): Int = when {
        a.move == STRIKE -> harm(foe, strikeOf(actor, a.die), has(actor, "thorn"))
        a.move == OWN -> when (party.heroes[actor].kind.id) {
            "smith", "sling", "lock" -> harm(foe, ownOf(actor, a.die), true)
            "survey" -> harm(foe, 1 + own(actor) / 2, true)
            "wick" -> harm(foe, ownOf(actor, a.die), false)
            else -> -1
        }
        a.move >= ITEM && tables.things[a.move - ITEM].id == "fire" -> harm(foe, 3, true)
        else -> -1
    }

    /** What happened, in words. */
    private fun hit(target: Int, raw: Int, through: Boolean): String {
        val foe = foes[target]
        val much = harm(foe, raw, through)
        foe.health -= much
        if (foe.health > 0) return if (much == 0) "nothing to ${foe.kind.name}." else "$much to ${foe.kind.name}."
        foes.removeAt(target)
        return "$much to ${foe.kind.name}. Gone!"
    }
}
