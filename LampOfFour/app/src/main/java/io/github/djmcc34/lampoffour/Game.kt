package io.github.djmcc34.lampoffour

const val MOST_OIL = 18
const val BAG = 6
private const val EARLIEST_LAST = 14
private const val LATEST_LAST = 18

/** Something that can be chosen now. For an [act], the screen shows the die, the move and the target apart. */
class Option(val kind: Char, val label: String, val number: Int = 0, val act: Act? = null)

/** How a party member starts a run. */
class Member(val kind: Int, val tough: Int = 0, val skilled: Int = 0)

enum class Phase { EXPLORE, FIGHT, EVENT, CHEST, QUIET, LAST, READ, GEAR, BAG, WON, LOST }

/**
 * A run. It only ever offers [options] and takes the number of one with [choose]; everything else follows from the seed. So the seed, the party and
 * the numbers chosen are the whole save, and quitting never changes a roll.
 */
class Game(val tables: Tables, val seed: Long, val members: List<Member>, val depth: Int, val lesson: Boolean = false) {
    private val rng = Rng(seed)
    val party = members.map { Hero(tables.classes[it.kind], it.tough, it.skilled) }.let { heroes ->
        Party(heroes, IntArray(4) { heroes[it].kind.health + 2 * heroes[it].tough }, if (heroes.any { it.kind.id == "wick" }) 18 else 15, if (heroes.any { it.kind.id == "mender" }) 6 else 0, arrayListOf())
    }
    val dungeon = Dungeon(tables, rng)
    var room = 0
        private set
    private var before = 0
    var phase = Phase.EXPLORE
        private set
    var fight: Fight? = null
        private set
    var event: Event? = null
        private set
    var embers = 0
        private set
    var fights = 0
        private set
    private var found = -1 // the gear that somebody can have
    private val coming = ArrayList<String>() // what still happens before exploring goes on
    private val left = HashMap<Int, ArrayList<Foe>>() // foes that the party fled from
    private val met = HashSet<FoeKind>() // the same foes don't come twice while there are others
    private val unseen = tables.events.indices.toMutableList()
    private val scripted = if (lesson) arrayListOf("fight", "chest", "event", "quiet") else arrayListOf()

    /** What happened, one line each. The screen shows the ones since the last choice, the log all. */
    val log = ArrayList<String>()
    var newest = 0
        private set
    val choices = ArrayList<Int>()

    /** The die that was rolled for the last choice outside of a fight, or 0. */
    var rolled = 0
        private set

    var options: List<Option> = emptyList()
        private set

    init {
        if (tables.gear.isNotEmpty()) party.bag += tables.thing("bandage")
        say(if (lesson) "The old porter opens the gate. \"Only the upper hall today,\" he says. \"Learn how it goes.\"" else "The gate closes behind you. The lamp hisses. Every way leads down.")
        offer()
    }

    private fun say(s: String) { log += s }
    fun has(id: String) = (0..3).any { party.health[it] > 0 && party.heroes[it].kind.id == id }
    val seesBehindDoors get() = has("survey")
    private fun most(i: Int) = party.heroes[i].let { it.kind.health + 2 * it.tough + if (it.gear >= 0 && tables.things[it.gear].id == "boots*") 3 else 0 }
    fun mostHealth(i: Int) = most(i)
    val foundGear get() = found

    fun choose(i: Int) {
        val option = options[i]
        choices += i
        newest = log.size
        rolled = 0
        when (phase) {
            Phase.EXPLORE -> explore(option)
            Phase.FIGHT -> fightOn(option)
            Phase.EVENT -> decide(event!!.choices[option.number])
            Phase.CHEST -> chest(option.number)
            Phase.QUIET -> quiet(option.number)
            Phase.LAST -> if (option.number == 0) begin("last") else { room = before; phase = Phase.EXPLORE }
            Phase.GEAR -> give(option.number)
            Phase.BAG -> if (option.kind == 'I') { pour(option.number); goOn() } else { say("You leave the ${tables.things[party.bag[option.number]].name}."); party.bag.removeAt(option.number); goOn() }
            Phase.READ -> goOn()
            Phase.WON, Phase.LOST -> Unit
        }
        offer()
    }

    // === SECTION: Exploring ===

    private fun explore(option: Option) {
        val n = option.number
        when (option.kind) {
            'D' -> go(n)
            'S' -> swap(n / 4, n % 4)
            'I' -> {
                if (tables.things[party.bag[n / 4]].id == "oil") return pour(n / 4)
                party.bag.removeAt(n / 4)
                heal(n % 4, 4)
                say("Bandage: ${party.heroes[n % 4].kind.name} has ${party.health[n % 4]} health.")
            }
            'B' -> {
                val die = rng.die()
                val mender = (0..3).first { party.heroes[it].kind.id == "mender" }
                party.herbs--
                val much = (die + 1) / 2 + 2 + party.heroes[mender].skilled + if (party.heroes[mender].gear.let { it >= 0 && tables.things[it].id == "gloves*" }) 1 else 0
                heal(n, much)
                say("Bind, with a $die: $much for ${party.heroes[n].kind.name}.")
            }
        }
    }

    private fun pour(at: Int) {
        party.bag.removeAt(at)
        party.oil = minOf(MOST_OIL, party.oil + 4)
        say("Oil flask: the lamp has ${party.oil} oil.")
    }

    private fun heal(i: Int, much: Int) { if (party.health[i] > 0) party.health[i] = minOf(most(i), party.health[i] + much) }

    private fun swap(a: Int, b: Int) {
        val heroes = party.heroes as MutableList<Hero>
        heroes[a] = heroes[b].also { heroes[b] = heroes[a] }
        party.health[a] = party.health[b].also { party.health[b] = party.health[a] }
        say("${party.heroes[a].kind.name} and ${party.heroes[b].kind.name} change places.")
    }

    private fun go(side: Int) {
        val door = dungeon.rooms[room].doors[side]!!
        before = room
        if (door.to >= 0) {
            room = door.to
            val here = dungeon.rooms[room]
            if (!here.done) enter(here) else say(if (here.name.isEmpty()) "You have been here." else "${here.name}. You have been here.")
            return
        }
        val count = dungeon.rooms.size + 1
        val last = if (lesson) count >= 6 else count >= LATEST_LAST || count >= EARLIEST_LAST && rng.die() >= 5
        room = dungeon.open(room, side, last)
        val here = dungeon.rooms[room]
        if (scripted.isNotEmpty() && here.content != "last") here.content = scripted.removeAt(0)
        if (party.oil > 0) {
            party.oil--
            if (party.oil == 0) say("The lamp goes out. In the dark all blows are harder.")
        } else {
            val first = (0..3).first { party.health[it] > 0 }
            if (party.health[first] > 1) party.health[first]--
            say("In the dark, ${party.heroes[first].kind.name} stumbles.")
        }
        enter(here)
    }

    /** The sides to go through from here to the nearest closed door, or else to the Great Lamp. Rooms with foes are in the way. */
    fun way(): List<Int> {
        val rooms = dungeon.rooms
        val from = arrayOfNulls<Pair<Int, Int>>(rooms.size) // the room before, and the side that was left by
        val order = arrayListOf(room)
        var at = 0
        fun back(to: Int): List<Int> { val sides = ArrayList<Int>(); var r = to; while (r != room) { from[r]!!.let { sides.add(0, it.second); r = it.first } }; return sides }
        while (at < order.size) {
            val r = order[at++]
            if (r != room && !rooms[r].done) continue
            for (side in 0..3) if (rooms[r].doors[side]?.to == -1) return back(r) + side
            for (side in 0..3) rooms[r].doors[side]?.let { if (it.to != room && from[it.to] == null) { from[it.to] = r to side; order += it.to } }
        }
        return rooms.indexOfFirst { it.content == "last" }.let { if (it >= 0 && it != room && from[it] != null) back(it) else emptyList() }
    }

    private fun enter(here: Room) {
        when (here.content) {
            "fight" -> begin("fight")
            "last" -> {
                if (here.name.isEmpty()) {
                    for (i in 0..3) heal(i, 5)
                    say("On the last stairs you sit down once more. Everybody heals 5.")
                }
                here.name = "The Great Lamp"
                phase = Phase.LAST
                say("The Great Lamp, tall as a house and cold. Somebody sits before it.")
            }
            "chest" -> { here.name = "A chest"; phase = Phase.CHEST; say("A chest, chained to the wall. The lock looks at you.") }
            "quiet" -> { here.name = "A quiet place"; phase = Phase.QUIET; say("A dry corner, and no sound. You could stay a moment.") }
            "event" -> {
                if (unseen.isEmpty()) unseen += tables.events.indices
                event = tables.events[unseen.removeAt(rng.below(unseen.size))]
                here.name = event!!.name
                phase = Phase.EVENT
                say(event!!.text)
            }
            else -> { here.done = true; say(EMPTY[rng.below(EMPTY.size)]) }
        }
    }

    // === SECTION: Things that happen ===

    private fun decide(choice: Choice) {
        val result = if (choice.roll == 0) choice.then else {
            val die = rng.die()
            val helps = choice.good != "-" && has(choice.good)
            val total = die + if (helps) 2 else 0
            rolled = die
            say("${choice.label}: $die" + (if (helps) " + 2" else "") + if (total >= choice.roll) ", enough." else ", not enough.")
            if (total >= choice.roll) choice.then else choice.otherwise
        }
        if (result.text != "-") say(result.text)
        dungeon.rooms[room].done = true
        coming += result.effects
        phase = Phase.READ
        effects()
    }

    /** What can happen at once does; the rest waits until the text has been read. */
    private fun effects() {
        val later = ArrayList<String>()
        for (e in coming) {
            val word = e.trimEnd { it.isDigit() || it == '+' || it == '-' }
            val n = e.drop(word.length).toIntOrNull() ?: 0
            when (word) {
                "oil" -> { party.oil = (party.oil + n).coerceIn(0, MOST_OIL); say(if (n > 0) "$n oil more." else "${-n} oil less.") }
                "heal" -> if (n > 0) { for (i in 0..3) heal(i, n); say("Everybody heals $n.") }
                "mend" -> (0..3).minByOrNull { party.health[it] - most(it) }?.let { party.health[it] = most(it); say("${party.heroes[it].kind.name} is well again.") }
                "hurt" -> hurt((0..3).filter { party.health[it] > 0 }.let { it[rng.below(it.size)] }, n)
                "hurtall" -> for (i in 0..3) if (party.health[i] > 0) hurt(i, n)
                "ember" -> { embers += n; say(if (n == 1) "1 ember." else "$n embers.") }
                "herb" -> { party.herbs += n; say("$n herbs.") }
                "none" -> Unit
                else -> later += word
            }
        }
        coming.clear()
        coming += later
    }

    /** Outside of fights nobody falls. */
    private fun hurt(i: Int, n: Int) {
        party.health[i] = maxOf(1, party.health[i] - n)
        say("${party.heroes[i].kind.name} loses $n health.")
    }

    private fun chest(choice: Int) {
        dungeon.rooms[room].done = true
        phase = Phase.READ
        if (choice == 1) return say("You leave it. It rattles, disappointed.")
        val die = rng.die()
        val total = die + if (has("lock")) 2 else 0
        rolled = die
        say("The lock: $die" + if (total > die) " + 2." else ".")
        if (total <= 2) { say("A spring, and a needle."); coming += "hurt+2"; coming += "item" } else coming += if (total >= 6) "gear" else "item"
        effects()
    }

    private fun quiet(choice: Int) {
        dungeon.rooms[room].done = true
        phase = Phase.READ
        when (choice) {
            0 -> coming += "heal+3"
            1 -> coming += "oil+3"
            else -> coming += "herb+3"
        }
        effects()
    }

    /** The next thing that waits, or back to exploring. */
    private fun goOn() {
        phase = Phase.EXPLORE
        if (party.bag.size > BAG) { phase = Phase.BAG; say("The bag holds $BAG things. Something has to go."); return }
        if (coming.isEmpty()) return
        when (coming.removeAt(0)) {
            "item" -> {
                val thing = tables.items[rng.below(tables.items.size)]
                party.bag += thing
                say("You find: ${tables.things[thing].name}. ${tables.things[thing].about}")
                phase = Phase.READ
            }
            "gear" -> {
                val worn = party.heroes.map { it.gear }
                val free = tables.gear.filter { it !in worn }
                found = free[rng.below(free.size)]
                say("You find: ${tables.things[found].name}. ${tables.things[found].about}")
                phase = Phase.GEAR
            }
            "fight" -> begin("fight")
        }
    }

    private fun give(to: Int) {
        if (to < 4) {
            party.heroes[to].gear = found
            party.health[to] = minOf(party.health[to], most(to))
            if (tables.things[found].id == "boots*") heal(to, 3)
            say("${party.heroes[to].kind.name} takes the ${tables.things[found].name}.")
        }
        goOn()
    }

    // === SECTION: Fights ===

    private fun begin(kind: String) {
        val old = left.remove(room) // fled from before
        val foes = old ?: ArrayList<Foe>().also { all ->
            val tier = if (kind == "last") 4 else if (lesson) 1 else intArrayOf(1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 2, 2).getOrElse(dungeon.rooms.size - 2) { 3 }
            val kinds = tables.foes.filter { it.tier == tier }.let { of -> of.filter { it !in met }.ifEmpty { of } }
            val one = if (lesson) (if (tier == 4) tables.foes[0] else kinds[1]) else kinds[rng.below(kinds.size)]
            val count = one.least + rng.below(one.most - one.least + 1)
            met += one
            repeat(if (lesson && tier == 4) 4 else count) { all += Foe(one, one.health) }
            say(if (lesson && tier == 4) "Four soot rats sit before the lamp and hiss. \"Not today,\" they seem to say." else one.greeting)
        }
        if (old != null) say("They are still here, and no friendlier.")
        dungeon.rooms[room].let { if (it.name.isEmpty()) it.name = "A fight" }
        val fresh = Fight(tables, party, foes, depth, rng, ::say)
        if (old == null) for (foe in foes) foe.health = fresh.healthOf(foe.kind)
        fight = fresh
        phase = Phase.FIGHT
        fights++
        fresh.start()
    }

    private fun fightOn(option: Option) {
        val f = fight!!
        f.act(option.act!!)
        if (!f.over) return
        fight = null
        val here = dungeon.rooms[room]
        if (f.lost) { phase = Phase.LOST; say("The lamp falls and goes out. Somebody carries you up the stairs. You never find out who."); return }
        if (f.fled) {
            left[room] = f.foes
            room = before
            phase = Phase.EXPLORE
            for (i in 0..3) if (party.health[i] <= 0) party.health[i] = 1
            return
        }
        for (i in 0..3) {
            if (party.health[i] <= 0) party.health[i] = 1
            else if (party.heroes[i].gear.let { it >= 0 && tables.things[it].id == "wool*" }) heal(i, 1)
        }
        here.done = true
        if (here.content == "last") {
            embers += 5 + depth
            phase = Phase.WON
            say("Four hands turn the wheel. The Great Lamp catches, and up in the town all the windows light up at once.")
            return
        }
        embers++
        val die = rng.die()
        rolled = die
        say("Won! 1 ember. You look around, with a $die.")
        when (die) { 3, 4, 5 -> coming += "item"; 6 -> coming += "gear"; else -> say("Nothing.") }
        phase = Phase.READ
        if (coming.isNotEmpty()) goOn()
    }

    // === SECTION: What can be chosen ===

    private fun offer() {
        options = when (phase) {
            Phase.EXPLORE -> exploring()
            Phase.FIGHT -> fight!!.let { f -> f.acts().map { Option('A', "", act = it) } }
            Phase.EVENT -> event!!.choices.mapIndexed { i, c -> Option('C', c.label, i) }
            Phase.CHEST -> listOf(Option('C', "Open it", 0), Option('C', "Leave it", 1))
            Phase.QUIET -> listOfNotNull(Option('C', "Rest: everybody heals 3", 0), Option('C', "Tend the lamp: 3 oil", 1), if (has("mender")) Option('C', "Look for herbs: 3", 2) else null)
            Phase.LAST -> listOf(Option('C', "Go in", 0), Option('C', "Not yet", 1))
            Phase.READ -> listOf(Option('C', "Go on"))
            Phase.GEAR -> party.heroes.mapIndexed { i, h -> Option('C', h.kind.name + if (h.gear < 0) "" else ", for the ${tables.things[h.gear].name}", i) } + Option('C', "Leave it", 4)
            Phase.BAG -> party.bag.mapIndexed { i, t -> Option('C', "Leave the ${tables.things[t].name}", i) } +
                party.bag.indexOf(tables.thing("oil")).let { if (it < 0 || party.oil >= MOST_OIL) emptyList() else listOf(Option('I', "Pour the oil in now", it)) }
            Phase.WON, Phase.LOST -> emptyList()
        }
    }

    private fun exploring(): List<Option> {
        val all = ArrayList<Option>()
        val here = dungeon.rooms[room]
        for (side in 0..3) if (here.doors[side] != null) all += Option('D', SIDES[side], side)
        party.bag.forEachIndexed { i, t ->
            if (party.bag.indexOf(t) == i) when (tables.things[t].id) {
                "oil" -> if (party.oil < MOST_OIL) all += Option('I', "Oil flask: 4 oil", i * 4)
                "bandage" -> for (h in 0..3) if (party.health[h] < most(h)) all += Option('I', "Bandage for ${party.heroes[h].kind.name}", i * 4 + h)
            }
        }
        if (party.herbs > 0) for (h in 0..3) if (party.health[h] < most(h)) all += Option('B', "Bind ${party.heroes[h].kind.name}", h)
        for (a in 0..2) for (b in a + 1..3) all += Option('S', "${party.heroes[a].kind.name} and ${party.heroes[b].kind.name}", a * 4 + b)
        return all
    }
}

private val SIDES = listOf("North", "East", "South", "West")
private val EMPTY = listOf("Nothing here but dust.", "An empty room. Somebody has swept it.", "Water drips. Nothing else.", "A row of hooks for lamps. All empty.", "Your steps come back a moment late.")
