package io.github.djmcc34.longdawn

import kotlin.math.abs
import kotlin.random.Random

// === SECTION: Setup ===

const val SIZE = 48
private const val CELLS = SIZE * SIZE
const val MAX_PEOPLE = 9

/** With an Aqueduct. */
const val MORE_PEOPLE = 12
const val MAX_HEALTH = 3

/** Units on one boat. */
const val ROOM = 4

/** Owner 0 is the player, 1..TRIBES are the others. */
const val PLAYER = 0
const val TRIBES = 6

/** At war with the player from the start. */
private val HOSTILE = setOf(3, 5)
private const val SAVE_VERSION = "8"

/** How long a tribe stays angry, in turns, when the war is older than the player or started by an attack. */
private const val OLD_ANGER = 40
private const val NEW_ANGER = 25

/** How long a tribe keeps the peace for certain. */
private const val TRUCE = 30

/** The fewest cities that win, so that a few quick ones on an empty world don't. */
private const val MANY_CITIES = 12

/** What a unit eats that is more than the cities feed for free. */
const val RATION = 2

/** When one tribe starts to outgrow the others, and from how many cities on the player hears about it. */
private const val LEADER_FROM = 50
private const val LEADER_NEWS = 5

/** When tribes start to build boats and warships. */
private const val BOATS_FROM = 60
private const val WARSHIPS_FROM = 100

// === SECTION: Types ===

/**
 * [pace] is how fast tribes develop, in quarters; [army] how many units they have to spare; one in [peace] turns a neighbor may declare war;
 * and what [share] of all cities, in percent, one tribe needs to rule the world.
 */
enum class Level(val pace: Int, val army: Int, val peace: Int, val share: Int) { EASY(3, 4, 120, 50), NORMAL(4, 5, 60, 40), HARD(6, 7, 30, 33) }

enum class Terrain(val food: Int, val work: Int) { GRASS(2, 1), FOREST(1, 2), HILL(0, 3), WATER(2, 0) }

/** Settlers and scouts can't fight. */
enum class Kind(val moves: Int, val attack: Int = 0, val defense: Int = 0) {
    SETTLER(1), SCOUT(2), WARRIOR(1, 2, 2), SPEARMAN(1, 2, 4), ARCHER(1, 4, 1), HORSEMAN(2, 3, 2), SWORDSMAN(1, 5, 4), CATAPULT(1, 1, 1),
    BOAT(3, 0, 1), WARSHIP(3, 4, 3);

    val fights get() = attack > 0
    val sails get() = this == BOAT || this == WARSHIP
}

/** Learned with research points, which come from people and libraries. [needs] have to be known first. */
enum class Tech(vararg val needs: Tech) {
    FARMING, MINING, BRONZE, ARCHERY, FORESTRY, FISHING, WRITING,
    RIDING(FARMING), MASONRY(MINING), IRON(BRONZE, MINING), MEDICINE(WRITING), MATHEMATICS(WRITING, MASONRY),
    SAILING(FISHING), NAVIGATION(SAILING, BRONZE),
    TRADE(RIDING, WRITING), ENGINEERING(MATHEMATICS), EDUCATION(MEDICINE, MATHEMATICS), MACHINERY(ENGINEERING, IRON)
}

/** GATHER never finishes: it turns work into food. Saved by number, so new ones go last. */
enum class Build(val cost: Int, val kind: Kind? = null, val needs: Tech? = null) {
    SCOUT(12, Kind.SCOUT), SETTLER(40, Kind.SETTLER), WARRIOR(20, Kind.WARRIOR),
    SPEARMAN(30, Kind.SPEARMAN, Tech.BRONZE), ARCHER(30, Kind.ARCHER, Tech.ARCHERY), HORSEMAN(40, Kind.HORSEMAN, Tech.RIDING),
    SWORDSMAN(50, Kind.SWORDSMAN, Tech.IRON), CATAPULT(60, Kind.CATAPULT, Tech.MATHEMATICS),
    GRANARY(35), WORKSHOP(35), LIBRARY(40, needs = Tech.WRITING), WALLS(40, needs = Tech.MASONRY), GATHER(0),
    BOAT(30, Kind.BOAT, Tech.SAILING), WARSHIP(50, Kind.WARSHIP, Tech.NAVIGATION),
    MARKET(50, needs = Tech.TRADE), HARBOR(50, needs = Tech.SAILING), SCHOOL(70, needs = Tech.EDUCATION),
    FORGE(70, needs = Tech.MACHINERY), AQUEDUCT(60, needs = Tech.ENGINEERING);

    val isBuilding get() = kind == null && this != GATHER
}

enum class Find { FOOD, WORK, PERSON, WARRIOR, MAP }

enum class Event {
    FOUND_FOOD, FOUND_WORK, FOUND_PERSON, FOUND_WARRIOR, FOUND_MAP,
    LEARNED,
    WE_HIT, WE_MISSED, WE_KILLED, WE_DIED, WE_TOOK_CITY,
    THEY_HIT, THEY_MISSED, THEY_KILLED, THEY_DIED, THEY_TOOK_CITY,
    WANT_PEACE, PEACE, REFUSED, DECLARED_WAR, TRIBES_FIGHT, TRIBE_TOOK_CITY,
    HUNGRY, WON_CITIES, WON_TECHS, LEADER, LEADER_GROWS, LEADER_WON,
}

/** Something to tell the player. [city] is a [City.id], or -1. [other] is the tribe that [tribe] fights. [count] is how many cities it has. */
class News(val event: Event, val tribe: Int = PLAYER, val city: Int = -1, val tech: Tech? = null, val other: Int = PLAYER, val count: Int = 0)

class Piece(
    val kind: Kind, val owner: Int, var cell: Int, var moves: Int = kind.moves, var target: Int = -1,
    var waiting: Boolean = false, var health: Int = MAX_HEALTH, var hit: Boolean = false,
    /** Stays put and needs no orders until woken. */
    var guard: Boolean = false,
) {
    /** Still needs an order this turn. */
    val idle get() = owner == PLAYER && moves > 0 && target == -1 && !waiting && !guard
}

/** [piece] went from one cell to the next. */
class Step(val piece: Piece, val from: Int, val to: Int)

/** [id] only picks the name: 0 until TRIBES for the first tribe cities, then the player's in order. */
class City(
    val id: Int, var owner: Int, val cell: Int, var people: Int = 1, var food: Int = 0, var work: Int = 0,
    var building: Build? = null, val buildings: MutableSet<Build> = mutableSetOf(),
    var health: Int = MAX_HEALTH, var hit: Boolean = false,
    /** Picks what to build by itself. */
    var auto: Boolean = false,
) {
    val foodToGrow get() = 8 + 8 * people
    val hasRoom get() = people < if (Build.AQUEDUCT in buildings) MORE_PEOPLE else MAX_PEOPLE
    fun bonus(build: Build, by: Int) = if (build in buildings) by else 0
}

// === SECTION: State ===

/** All rules, no Android. Cells are numbered row by row. */
class Game private constructor(
    private val terrain: List<Terrain>,
    private val seen: BooleanArray,
    private val war: BooleanArray,
    /** By tribe: turns until it has had enough of a war with the player, or until it may break the peace. */
    private val anger: IntArray,
    /** By tribe: the other tribe it is out to get, or 0. */
    private val rivals: IntArray,
    val techs: MutableSet<Tech>,
    val cities: MutableList<City>,
    val pieces: MutableList<Piece>,
    private val finds: MutableMap<Int, Find>,
    var research: Tech?,
    points: Int,
    turn: Int,
    winner: Int?,
    leader: Int,
    val level: Level,
    private val random: Random,
) {
    var turn = turn
        private set

    /** The player or a tribe. Only told once: the game goes on after that. */
    var winner = winner
        private set
    val won get() = winner == PLAYER

    /** The tribe that wants to rule the world, or 0. */
    var leader = leader
        private set

    /** Turns, as the tribes count them. */
    private val age get() = turn * level.pace / Level.NORMAL.pace

    /** Collected towards [research]. */
    var points = points
        private set

    /** Added to as things happen; whoever shows it clears it. */
    val news = mutableListOf<News>()

    /** What moved and where there was a fight, for whoever shows it and then clears it. */
    val steps = mutableListOf<Step>()
    val fights = mutableListOf<Int>()

    val myCities get() = cities.filter { it.owner == PLAYER }
    val myPieces get() = pieces.filter { it.owner == PLAYER }
    val isLost get() = cities.none { it.owner == PLAYER } && pieces.none { it.owner == PLAYER }

    fun isSeen(cell: Int) = seen[cell]

    /** What the player knows about a cell: null is unexplored. */
    fun terrainAt(cell: Int): Terrain? = if (seen[cell]) terrain[cell] else null
    fun hasFind(cell: Int) = seen[cell] && cell in finds
    fun cityAt(cell: Int) = cities.firstOrNull { it.cell == cell }

    /** The tribe the player can see at a cell, or null. */
    fun tribeAt(cell: Int): Int? = if (seen[cell]) othersAt(cell, PLAYER) else null

    fun atWar(tribe: Int) = war[tribe]

    fun hasMet(tribe: Int) = cities.any { it.owner == tribe && seen[it.cell] } || pieces.any { it.owner == tribe && seen[it.cell] }

    // === SECTION: Peace and war ===

    /** Anger runs out as a war goes on, sooner if it goes badly for the tribe. */
    fun wantsPeace(tribe: Int) = war[tribe] && anger[tribe] == 0

    fun askForPeace(tribe: Int) {
        val agreed = wantsPeace(tribe)
        if (agreed) {
            war[tribe] = false
            anger[tribe] = TRUCE
        }
        news += News(if (agreed) Event.PEACE else Event.REFUSED, tribe)
    }

    fun townsOf(owner: Int) = cities.count { it.owner == owner }

    private fun areNear(a: Int, b: Int) =
        cities.any { city -> city.owner == a && cities.any { it.owner == b && distance(it.cell, city.cell) <= 10 } }

    /** Who is angry with whom changes with time, and only between neighbors. */
    private fun politics() {
        if (age >= LEADER_FROM && winner == null && (leader == 0 || townsOf(leader) == 0)) {
            leader = (1..TRIBES).maxByOrNull { townsOf(it) }!!.takeIf { townsOf(it) > 0 } ?: 0
            if (leader != 0) news += News(Event.LEADER, leader)
        }
        for (tribe in 1..TRIBES) {
            if (anger[tribe] > 0) {
                if ((!war[tribe] || hasMet(tribe)) && --anger[tribe] == 0 && war[tribe]) news += News(Event.WANT_PEACE, tribe)
            } else if (!war[tribe] && random.nextInt(level.peace) == 0 && areNear(tribe, PLAYER) &&
                // One enemy at a time.
                (1..TRIBES).none { war[it] && anger[it] > 0 && hasMet(it) }) {
                war[tribe] = true
                anger[tribe] = NEW_ANGER
                news += News(Event.DECLARED_WAR, tribe)
            }
            if (tribe == leader) { // always after the nearest tribe
                val towns = cities.filter { it.owner == leader }
                rivals[leader] = cities.filter { it.owner != leader && it.owner != PLAYER }
                    .minByOrNull { city -> towns.minOfOrNull { distance(it.cell, city.cell) } ?: SIZE }?.owner ?: 0
            } else if (rivals[tribe] != 0) {
                if (random.nextInt(25) == 0 || cities.none { it.owner == rivals[tribe] }) rivals[tribe] = 0
            } else if (age >= 30 && random.nextInt(40) == 0) {
                val rival = (1..TRIBES).filter { it != tribe && areNear(tribe, it) }.randomOrNull(random) ?: continue
                rivals[tribe] = rival
                if (hasMet(tribe) && hasMet(rival)) news += News(Event.TRIBES_FIGHT, tribe, other = rival)
            }
        }
    }

    private fun othersAt(cell: Int, owner: Int) = cityAt(cell)?.owner?.takeIf { it != owner }
        ?: pieces.firstOrNull { it.cell == cell && it.owner != owner }?.owner

    private fun canFight(a: Int, b: Int) =
        if (a == PLAYER) war[b] else if (b == PLAYER) war[a] else rivals[a] == b || rivals[b] == a

    // === SECTION: Moving ===

    private fun reveal(center: Int, radius: Int) {
        for (cell in around(center, radius)) seen[cell] = true
    }

    /**
     * The cells on a shortest way to [target], without the start; empty if there is none.
     * The player's unexplored cells count as passable. Only a fighter's way may end at somebody else's cell.
     * Ships need water or a city of their own; the others only get on water where a boat has room.
     */
    fun route(piece: Piece, target: Int): List<Int> {
        val all = piece.owner != PLAYER
        val taken = BooleanArray(CELLS)
        for (city in cities) if (city.owner != piece.owner) taken[city.cell] = true
        for (other in pieces) if (other.owner != piece.owner) taken[other.cell] = true
        val steps = stepsTo(target, piece.cell) {
            val known = all || seen[it]
            !known || it == piece.cell || when {
                taken[it] -> it == target && piece.kind.fights && (piece.kind.sails || terrain[it] != Terrain.WATER)
                terrain[it] == Terrain.WATER -> piece.kind.sails || it == target && hasRoom(piece.owner, it)
                else -> !piece.kind.sails || cityAt(it)?.owner == piece.owner
            }
        }
        if (steps[piece.cell] <= 0) return emptyList()
        val route = mutableListOf<Int>()
        var at = piece.cell
        while (at != target) {
            at = neighbors(at).first { steps[it] == steps[at] - 1 }
            route += at
        }
        return route
    }

    /** Whoever is not a ship but on water is on a boat. */
    fun aboard(cell: Int) = if (terrain[cell] == Terrain.WATER) pieces.filter { it.cell == cell && !it.kind.sails } else emptyList()

    private fun hasRoom(owner: Int, cell: Int) =
        pieces.count { it.cell == cell && it.owner == owner && it.kind == Kind.BOAT } * ROOM > aboard(cell).size

    /** Sends a piece off; it keeps walking on later turns. Aiming at a peaceful tribe starts a war. False if it can't get there. */
    fun send(piece: Piece, target: Int): Boolean {
        if (route(piece, target).isEmpty()) return false
        tribeAt(target)?.let {
            if (!war[it] || anger[it] == 0) anger[it] = NEW_ANGER
            war[it] = true
        }
        piece.target = target
        walk(piece)
        return true
    }

    /** The units that take orders together with [piece], itself included: same place, same kind, equally ready. */
    fun mates(piece: Piece) = company(piece).filter { it.kind == piece.kind }

    /** Like [mates], but of every kind. Ships and those on land can't go to the same places, so they never mix. */
    fun company(piece: Piece) = myPieces.filter {
        it.cell == piece.cell && it.kind.sails == piece.kind.sails && it.target == -1 && !it.waiting && !it.guard && (it.moves > 0) == (piece.moves > 0)
    }

    /** How many of the same kind stay behind when [piece] and its mates go: on guard, still walking or out of moves. */
    fun resting(piece: Piece) = myPieces.count { it.cell == piece.cell && it.kind == piece.kind } - mates(piece).size

    private fun walk(piece: Piece) {
        while (piece.moves > 0 && piece.target != -1) {
            val step = route(piece, piece.target).firstOrNull()
            val other = step?.let { othersAt(it, piece.owner) }
            if (step == null || other != null && !canFight(piece.owner, other)) { // blocked, so ask for a new order
                piece.target = -1
                return
            }
            if (other != null) return attack(piece, step)
            piece.moves--
            arrive(piece, step)
            if (step == piece.target) piece.target = -1
        }
    }

    private fun arrive(piece: Piece, cell: Int) {
        steps += Step(piece, piece.cell, cell)
        // Passengers sleep, so that they don't ask for orders all the way.
        for (it in if (piece.kind == Kind.BOAT) aboard(piece.cell).take(ROOM) else emptyList()) {
            steps += Step(it, it.cell, cell)
            it.cell = cell
            it.target = -1
            it.guard = true
        }
        piece.cell = cell
        if (piece.owner != PLAYER) return
        if (!piece.kind.sails && terrain[cell] == Terrain.WATER) piece.guard = true
        reveal(cell, if (piece.kind.sails) 2 else 1)
        val find = finds.remove(cell) ?: return
        val city = myCities.minByOrNull { distance(it.cell, cell) }
        when {
            find == Find.WARRIOR -> {
                pieces += Piece(Kind.WARRIOR, PLAYER, cell, moves = 0)
                news += News(Event.FOUND_WARRIOR)
            }
            find == Find.FOOD && city != null -> {
                city.food += 10
                news += News(Event.FOUND_FOOD, city = city.id)
            }
            find == Find.WORK && city != null -> {
                city.work += 10
                news += News(Event.FOUND_WORK, city = city.id)
            }
            find == Find.PERSON && city != null && city.hasRoom -> {
                city.people++
                news += News(Event.FOUND_PERSON, city = city.id)
            }
            else -> { // also when there is no city yet to use the find
                reveal(cell, 5)
                news += News(Event.FOUND_MAP)
            }
        }
    }

    // === SECTION: Fighting ===

    private fun bronze(piece: Piece) = if (piece.owner == PLAYER && piece.kind == Kind.WARRIOR && Tech.BRONZE in techs) 1 else 0

    /** Who stands up to an attack by [attacker] on [cell]: the best defender. At sea that is a ship, not its passengers. */
    private fun defender(cell: Int, attacker: Int) = pieces
        .filter { it.cell == cell && it.owner != attacker && if (terrain[cell] == Terrain.WATER) it.kind.sails else it.kind.fights }
        .maxByOrNull { it.kind.defense }

    /** The tribe's unit the player would have to fight at a cell, or null. */
    fun tribePieceAt(cell: Int) = if (seen[cell]) defender(cell, PLAYER) else null

    /** How hard [piece] hits whoever is at [cell]. */
    fun strength(piece: Piece, cell: Int) = if (piece.kind == Kind.CATAPULT && cityAt(cell) != null) 8 else piece.kind.attack + bronze(piece)

    /** One round: the loser loses a point of health. Fighters shield the city, the city shields everybody else. */
    private fun attack(attacker: Piece, cell: Int) {
        val mine = attacker.owner == PLAYER
        val victim = othersAt(cell, attacker.owner)!!
        val tribe = if (mine) victim else attacker.owner
        fun tell(we: Event, they: Event) {
            val event = if (mine) we else they
            if (!mine && victim != PLAYER) { // the player only hears about cities they know
                if (event == Event.THEY_TOOK_CITY && seen[cell]) news += News(Event.TRIBE_TOOK_CITY, tribe, cityAt(cell)!!.id)
                return
            }
            news += News(event, tribe, cityAt(cell)?.id ?: -1)
            val change = when (event) {
                Event.WE_TOOK_CITY -> -10
                Event.WE_KILLED, Event.THEY_DIED -> -5
                Event.WE_DIED, Event.THEY_KILLED -> 3
                Event.THEY_TOOK_CITY -> 5
                else -> 0
            }
            // Never quite to 0: that is announced at the end of a turn.
            anger[tribe] = (anger[tribe] + change).coerceIn(1, OLD_ANGER)
        }
        fights += cell
        attacker.moves = 0
        attacker.target = -1
        val city = cityAt(cell)
        val defender = defender(cell, attacker.owner)
        val defense = (if (defender != null) defender.kind.defense + bronze(defender) + (if (city != null) 1 else 0) else if (city != null) 2 else 0) +
            (city?.bonus(Build.WALLS, 2) ?: 0)
        val attack = strength(attacker, cell)
        city?.hit = true
        defender?.hit = true
        if (random.nextInt(attack + defense) >= attack) {
            attacker.health--
            if (attacker.health > 0) return tell(Event.WE_MISSED, Event.THEY_MISSED)
            pieces -= attacker
            return tell(Event.WE_DIED, Event.THEY_DIED)
        }
        if (defender != null) {
            defender.health--
            if (defender.health > 0) return tell(Event.WE_HIT, Event.THEY_HIT)
            pieces -= defender
            // Whoever has no boat left goes down with it.
            pieces -= aboard(cell).drop(ROOM * pieces.count { it.cell == cell && it.kind == Kind.BOAT }).toSet()
            if (city != null || defender(cell, attacker.owner) != null) return tell(Event.WE_KILLED, Event.THEY_KILLED)
        } else if (city != null) {
            // Ships can't move in, so they can't finish a city off.
            city.health = maxOf(if (attacker.kind.sails) 1 else 0, city.health - 1)
            if (city.health > 0) return tell(Event.WE_HIT, Event.THEY_HIT)
        }
        // Nobody is left to stop the attacker from moving in.
        pieces.removeAll { it.cell == cell && it.owner != attacker.owner }
        if (city == null) tell(Event.WE_KILLED, Event.THEY_KILLED)
        else {
            tell(Event.WE_TOOK_CITY, Event.THEY_TOOK_CITY)
            city.owner = attacker.owner
            city.people = maxOf(1, city.people - 1)
            city.health = 1
            city.building = null
            city.auto = false
            if (mine) reveal(cell, 2)
        }
        if (!attacker.kind.sails) arrive(attacker, cell)
    }

    // === SECTION: Cities ===

    fun canFound(settler: Piece) =
        settler.kind == Kind.SETTLER && settler.moves > 0 && terrain[settler.cell] != Terrain.WATER && cities.none { distance(it.cell, settler.cell) < 3 }

    fun foundCity(settler: Piece): City? {
        if (!canFound(settler)) return null
        pieces -= settler
        if (settler.owner == PLAYER) reveal(settler.cell, 2)
        return City((cities.maxOfOrNull { it.id } ?: -1) + 1, settler.owner, settler.cell).also { cities += it }
    }

    private fun better(owner: Int, tech: Tech) = if (owner == PLAYER && tech in techs) 1 else 0

    fun food(land: Terrain, owner: Int) = land.food + when (land) {
        Terrain.GRASS -> better(owner, Tech.FARMING)
        Terrain.WATER -> better(owner, Tech.FISHING)
        else -> 0
    }

    fun work(land: Terrain, owner: Int) = land.work + when (land) {
        Terrain.HILL -> better(owner, Tech.MINING)
        Terrain.FOREST -> better(owner, Tech.FORESTRY)
        else -> 0
    }

    /** Everyone works one of the cells around the city, the richest first. */
    private fun worked(city: City) = around(city.cell, 1)
        .filter { it != city.cell }
        .map { terrain[it] }
        .sortedWith(compareByDescending<Terrain> { food(it, city.owner) + work(it, city.owner) }.thenByDescending { it.food })
        .take(city.people)

    fun workPerTurn(city: City) = 2 + worked(city).sumOf { work(it, city.owner) } +
        city.bonus(Build.WORKSHOP, 2) + city.bonus(Build.FORGE, 4)

    /** Before the army eats. */
    private fun harvest(city: City) = 2 + worked(city).sumOf { food(it, city.owner) } - city.people +
        city.bonus(Build.GRANARY, 2) + city.bonus(Build.HARBOR, 3) + if (city.building == Build.GATHER) workPerTurn(city) / 2 else 0

    // === SECTION: Feeding the army ===

    fun foodPerTurn(city: City) = harvest(city) - foodForArmy(city)

    /** Units that have to be fed. Settlers live on what they took along. */
    val army get() = myPieces.count { it.kind != Kind.SETTLER }

    /** Units the cities feed without noticing. */
    val fedFree get() = 6 + myCities.sumOf { 4 + it.bonus(Build.MARKET, 4) }

    /** Every unit beyond that eats, from the city that has the most to spare. */
    private fun rations(): Map<City, Int> {
        val spare = myCities.associateWithTo(mutableMapOf()) { harvest(it) }
        val before = spare.toMap()
        if (spare.isNotEmpty()) repeat(army - fedFree) {
            val city = spare.maxByOrNull { it.value }!!.key
            spare[city] = spare.getValue(city) - RATION
        }
        return before.mapValues { (city, food) -> food - spare.getValue(city) }
    }

    fun foodForArmy(city: City) = rations()[city] ?: 0

    /** Boats with somebody aboard are needed. */
    fun canDismiss(piece: Piece) = piece.kind != Kind.BOAT || aboard(piece.cell).isEmpty()

    fun dismiss(piece: Piece) {
        if (canDismiss(piece)) pieces -= piece
    }

    /** The cheapest unit leaves. */
    private fun desert() {
        val piece = myPieces.filter { it.kind != Kind.SETTLER && canDismiss(it) }
            .minByOrNull { piece -> Build.entries.first { it.kind == piece.kind }.cost } ?: return
        pieces -= piece
        if (news.none { it.event == Event.HUNGRY }) news += News(Event.HUNGRY)
    }

    // === SECTION: Building and learning ===

    /** A settler takes a person along, so the city needs two. */
    fun choices(city: City) = Build.entries.filterNot {
        it in city.buildings || it.needs != null && it.needs !in techs || it == Build.SETTLER && city.people < 2 ||
            (it.kind?.sails == true || it == Build.HARBOR) && neighbors(city.cell).none { cell -> terrain[cell] == Terrain.WATER }
    }.sortedBy { it == Build.GATHER }

    val learnable get() = Tech.entries.filter { it !in techs && techs.containsAll(it.needs.toList()) }

    /** Everybody adds a point a turn, whatever their city builds. */
    val pointsPerTurn get() = myCities.sumOf { it.people + it.bonus(Build.LIBRARY, 3) + it.bonus(Build.SCHOOL, 5) }

    /** Each one is harder than the last. */
    val techCost get() = 40 + 20 * techs.size + 10 * techs.size * techs.size

    val turnsToLearn get() = maxOf(1, (techCost - points + pointsPerTurn - 1) / maxOf(1, pointsPerTurn))

    private fun learn() {
        val tech = research ?: return
        points += pointsPerTurn
        if (points < techCost) return
        points -= techCost
        techs += tech
        research = null
        news += News(Event.LEARNED, tech = tech)
    }

    fun turnsToBuild(city: City, build: Build) =
        maxOf(1, (build.cost - city.work + workPerTurn(city) - 1) / workPerTurn(city))

    // === SECTION: Turn ===

    fun endTurn() {
        turn++
        learn()
        politics()
        val led = townsOf(leader)
        val rations = rations()
        var hungry = 0
        for (city in cities) {
            if (!city.hit && city.health < MAX_HEALTH) city.health++
            city.hit = false
            if (city.owner != PLAYER) city.building = tribeChoice(city)
            val ration = rations[city] ?: 0
            if (ration > 0 && city.food + harvest(city) < ration) hungry++
            grow(city, ration)
            if (city.auto && city.building == null) decide(city)
        }
        repeat(hungry) { desert() }
        for (piece in pieces) {
            if (!piece.hit && piece.moves == piece.kind.moves) {
                piece.health = minOf(MAX_HEALTH, piece.health + 1 + better(piece.owner, Tech.MEDICINE))
            }
            piece.hit = false
            piece.moves = piece.kind.moves
            piece.waiting = false
        }
        for (piece in myPieces) if (piece in pieces) walk(piece)
        for (piece in pieces.filter { it.owner != PLAYER }) if (piece in pieces) moveTribe(piece)
        if (winner != null) return
        val towns = townsOf(leader)
        if (myCities.size >= citiesToWin || techs.size == Tech.entries.size) {
            winner = PLAYER
            news += News(if (myCities.size >= citiesToWin) Event.WON_CITIES else Event.WON_TECHS)
        } else if (leader != 0 && towns >= citiesToRule) {
            winner = leader
            news += News(Event.LEADER_WON, leader)
        } else if (leader != 0 && towns > led && towns >= LEADER_NEWS) news += News(Event.LEADER_GROWS, leader, count = towns)
    }

    /** For a tribe, less is enough: it can't win by knowledge. */
    val citiesToRule get() = maxOf(MANY_CITIES, (cities.size * level.share + 99) / 100)

    /** Two of every three in the world. */
    val citiesToWin get() = maxOf(MANY_CITIES, (cities.size * 2 + 2) / 3)

    /** What a city builds that decides for itself: a guard, then what helps it most, then more guards. Never a settler: that needs orders. */
    fun decide(city: City) {
        val choices = choices(city)
        val guards = pieces.count { it.cell == city.cell && it.owner == city.owner && it.kind.fights && !it.kind.sails }
        val guard = choices.filter { it.kind != null && it.kind.fights && !it.kind.sails }.maxBy { it.kind!!.defense }
        city.building = when {
            guards == 0 -> guard
            else -> AUTO.firstOrNull { it in choices && (it != Build.AQUEDUCT || !city.hasRoom) }
                ?: if (guards < 3 && army < fedFree) guard else Build.GATHER
        }
    }

    private fun grow(city: City, ration: Int) {
        val food = harvest(city) - ration
        val work = workPerTurn(city)
        city.food = maxOf(0, city.food + food)
        if (city.food >= city.foodToGrow) {
            if (city.hasRoom) {
                city.food -= city.foodToGrow
                city.people++
            } else city.food = city.foodToGrow
        }
        val build = city.building ?: return
        if (build == Build.GATHER) return
        city.work += work
        if (city.work < build.cost) return
        city.work -= build.cost
        city.building = null
        build.kind?.let { pieces += Piece(it, city.owner, city.cell, guard = city.auto) }
        if (build == Build.SETTLER) city.people = maxOf(1, city.people - 1)
        if (build.isBuilding) city.buildings += build
    }

    // === SECTION: Tribes ===

    private fun tribeChoice(city: City): Build {
        city.building?.let { if (it != Build.GATHER) return it }
        val towns = cities.filter { it.owner == city.owner }
        val army = pieces.count { it.owner == city.owner && it.kind.fights && !it.kind.sails }
        val leads = city.owner == leader
        val skill = age + if (leads) 30 else 0
        val settling = towns.any { it.building == Build.SETTLER } || pieces.any { it.owner == city.owner && it.kind == Kind.SETTLER }
        fun missing(build: Build) = towns.none { it.building == build } && pieces.none { it.owner == city.owner && it.kind == build.kind }
        fun canRaid() = raid(Piece(Kind.BOAT, city.owner, city.cell)) != null
        return when {
            // Tribes don't research: their army gets better with time.
            army < minOf(level.army, 1 + age / 15) + towns.size - 1 + if (leads) 4 + towns.size else 0 -> when {
                skill < 40 -> listOf(Build.WARRIOR)
                skill < 80 -> listOf(Build.WARRIOR, Build.SPEARMAN, Build.ARCHER)
                else -> listOf(Build.SPEARMAN, Build.HORSEMAN, Build.SWORDSMAN)
            }.random(random)
            city.people >= 3 && !settling && towns.size < minOf(if (leads) 8 else 4, 1 + age / 25) &&
                site(Piece(Kind.SETTLER, city.owner, city.cell)) != null -> Build.SETTLER
            Build.GRANARY !in city.buildings -> Build.GRANARY
            Build.WORKSHOP !in city.buildings -> Build.WORKSHOP
            age >= BOATS_FROM && missing(Build.BOAT) && canRaid() -> Build.BOAT
            Build.WALLS !in city.buildings && age >= 60 -> Build.WALLS
            age >= WARSHIPS_FROM && missing(Build.WARSHIP) && canRaid() -> Build.WARSHIP
            else -> Build.GATHER
        }
    }

    /** A good place near a tribe's settler for a city, a little further from the others than it has to be. */
    private fun site(settler: Piece): Int? = around(settler.cell, 8)
        .filter { cell -> terrain[cell] != Terrain.WATER && othersAt(cell, settler.owner) == null && cities.none { distance(it.cell, cell) < 4 } }
        .sortedByDescending { cell -> around(cell, 1).sumOf { terrain[it].food + terrain[it].work } - distance(cell, settler.cell) }
        .firstOrNull { route(settler, it).isNotEmpty() }

    private fun settle(settler: Piece) {
        if (settler.target == -1) {
            if (foundCity(settler) != null) return
            settler.target = site(settler) ?: -1
            if (settler.target == -1) { // no room left, so back home
                pieces -= settler
                home(settler)?.let { if (it.hasRoom) it.people++ }
                return
            }
        }
        walk(settler)
    }

    private fun home(piece: Piece) = cities.filter { it.owner == piece.owner }.minByOrNull { distance(it.cell, piece.cell) }

    private fun foes(tribe: Int) = (0..TRIBES).filter { it != tribe && canFight(tribe, it) && (it != PLAYER || anger[tribe] > 0) }

    /** Where a tribe's ship can put an army ashore next to an enemy city, or null. */
    private fun raid(ship: Piece): Int? {
        val foes = foes(ship.owner)
        val targets = cities.filter { it.owner in foes && distance(it.cell, ship.cell) <= 20 }.sortedBy { distance(it.cell, ship.cell) }
        if (targets.isEmpty()) return null
        val steps = stepsTo(ship.cell) { terrain[it] == Terrain.WATER || it == ship.cell }
        return targets.firstNotNullOfOrNull { city ->
            (neighbors(city.cell) + neighbors(city.cell).filter { terrain[it] != Terrain.WATER }.flatMap { neighbors(it) })
                .filter { terrain[it] == Terrain.WATER && steps[it] >= 0 }.minByOrNull { steps[it] }
        }
    }

    /** Boats wait next to a city until somebody is aboard, and then bring them to an enemy's shore. Warships hunt. */
    private fun moveShip(ship: Piece) {
        fun go(target: Int) {
            ship.target = target
            walk(ship)
            ship.target = -1
        }
        if (ship.kind == Kind.WARSHIP) prey(ship)?.let { return go(it) }
        val docked = terrain[ship.cell] == Terrain.WATER && neighbors(ship.cell).any { cityAt(it)?.owner == ship.owner }
        val cargo = aboard(ship.cell).size
        if (cargo > 1 || cargo == 1 && (!docked || random.nextInt(6) == 0)) raid(ship)?.let { return go(it) }
        if (docked) return
        val steps = stepsTo(ship.cell) { terrain[it] == Terrain.WATER || it == ship.cell }
        cities.filter { it.owner == ship.owner }.flatMap { neighbors(it.cell) }
            .filter { terrain[it] == Terrain.WATER && steps[it] >= 0 }.minByOrNull { steps[it] }?.let { go(it) }
    }

    /** The nearest enemy a tribe's unit can get at. */
    private fun prey(piece: Piece): Int? {
        val foes = foes(piece.owner)
        return (cities.filter { it.owner in foes }.map { it.cell } + pieces.filter { it.owner in foes }.map { it.cell })
            .filter { distance(it, piece.cell) <= 7 }
            .sortedBy { distance(it, piece.cell) }
            .firstOrNull { route(piece, it).isNotEmpty() }
    }

    /** One unit guards each city. The others hunt whoever comes near an angry tribe, and otherwise wander around home. */
    private fun moveTribe(piece: Piece) {
        if (piece.kind == Kind.SETTLER) return settle(piece)
        if (piece.kind.sails) return moveShip(piece)
        fun guarded(city: City) = pieces.any { it.cell == city.cell && it.kind.fights && !it.kind.sails && it !== piece }
        fun go(target: Int) {
            piece.target = target
            walk(piece)
            piece.target = -1
        }
        val home = home(piece)
        if (home?.cell == piece.cell && !guarded(home)) return
        prey(piece)?.let { return go(it) }
        val empty = cities.filter { it.owner == piece.owner && !guarded(it) }.minByOrNull { distance(it.cell, piece.cell) }
        if (empty != null && route(piece, empty.cell).isNotEmpty()) return go(empty.cell)
        val foes = foes(piece.owner)
        if (piece.owner == leader) { // marches as far as it takes
            cities.filter { it.owner in foes }.sortedBy { distance(it.cell, piece.cell) }.take(3).firstOrNull { route(piece, it.cell).isNotEmpty() }?.let { return go(it.cell) }
        }
        if (foes.isNotEmpty()) {
            if (terrain[piece.cell] == Terrain.WATER) return // waits for the boat to get there
            pieces.firstOrNull {
                it.kind == Kind.BOAT && it.owner == piece.owner && terrain[it.cell] == Terrain.WATER && distance(it.cell, piece.cell) <= 5 && route(piece, it.cell).isNotEmpty()
            }?.let { return go(it.cell) }
        }
        neighbors(piece.cell).filter {
            terrain[it] != Terrain.WATER && othersAt(it, piece.owner) == null && (home == null || distance(it, home.cell) <= 3)
        }.randomOrNull(random)?.let { arrive(piece, it) }
    }

    // === SECTION: Saving ===

    fun save(): String = listOf(
        SAVE_VERSION,
        turn.toString(),
        terrain.joinToString("") { it.ordinal.toString() },
        flags(seen),
        flags(war),
        techs.joinToString(",") { it.ordinal.toString() },
        cities.joinToString(" ") {
            listOf(it.id, it.owner, it.cell, it.people, it.food, it.work, it.building?.ordinal ?: -1,
                it.buildings.sumOf { build -> 1 shl build.ordinal }, it.health, bit(it.hit), bit(it.auto)).joinToString(",")
        },
        pieces.joinToString(" ") {
            listOf(it.kind.ordinal, it.owner, it.cell, it.moves, it.target, if (it.guard) 2 else bit(it.waiting), it.health, bit(it.hit)).joinToString(",")
        },
        finds.entries.joinToString(" ") { "${it.key},${it.value.ordinal}" },
        "${research?.ordinal ?: -1},$points",
        anger.joinToString(","),
        rivals.joinToString(","),
        (winner ?: -1).toString(),
        "$leader,${level.ordinal}",
    ).joinToString(";")

    companion object {
        // === SECTION: New worlds ===

        /** In the order a city builds them when it decides for itself. */
        private val AUTO = listOf(Build.GRANARY, Build.LIBRARY, Build.WORKSHOP, Build.HARBOR, Build.SCHOOL, Build.FORGE, Build.AQUEDUCT, Build.WALLS, Build.MARKET)

        fun new(random: Random = Random, level: Level = Level.NORMAL): Game {
            while (true) {
                val start = random.nextInt(8, SIZE - 8) * SIZE + random.nextInt(8, SIZE - 8)
                val wild = wild(random, emptyMap(), start, listOf(start), TRIBES, 50) ?: continue
                // Somebody has to live near enough to meet early on.
                if (wild.homes.none { distance(it, start) <= 14 }) continue
                val pieces = mutableListOf(Piece(Kind.SETTLER, PLAYER, start), Piece(Kind.SCOUT, PLAYER, start))
                wild.homes.forEachIndexed { i, cell -> pieces += Piece(Kind.WARRIOR, i + 1, cell) }
                return Game(
                    wild.land, BooleanArray(CELLS), BooleanArray(TRIBES + 1) { it in HOSTILE }, IntArray(TRIBES + 1) { OLD_ANGER }, IntArray(TRIBES + 1), mutableSetOf(),
                    wild.homes.mapIndexedTo(mutableListOf()) { i, cell -> City(i, i + 1, cell, people = 2) },
                    pieces, wild.finds, null, 0, 1, null, 0, level, random,
                ).apply { reveal(start, 2) }
            }
        }

        private class Wild(val land: List<Terrain>, val homes: List<Int>, val finds: MutableMap<Int, Find>)

        /** Random land with a sea and islands around it everywhere except on the [kept] cells, with tribe homes away from [others]. Null if it turned out badly. */
        private fun wild(random: Random, kept: Map<Int, Terrain>, start: Int, others: List<Int>, tribes: Int, finds: Int): Wild? {
            fun ground() = random.nextInt(10).let { if (it < 5) Terrain.GRASS else if (it < 8) Terrain.FOREST else Terrain.HILL }
            fun edge(cell: Int) = minOf(cell / SIZE, cell % SIZE, SIZE - 1 - cell / SIZE, SIZE - 1 - cell % SIZE)
            val land = MutableList(CELLS) { if (edge(it) < 6) Terrain.WATER else ground() }
            repeat(30) {
                var cell = (0 until CELLS).filter { edge(it) in 1..3 }.random(random)
                repeat(12) {
                    land[cell] = ground()
                    cell = neighbors(cell).filter { edge(it) > 0 }.random(random)
                }
            }
            repeat(28) {
                var cell = random.nextInt(CELLS)
                repeat(14) {
                    land[cell] = Terrain.WATER
                    cell = neighbors(cell).random(random)
                }
            }
            for ((cell, terrain) in kept) land[cell] = terrain
            if (land[start] == Terrain.WATER) return null
            val steps = stepsTo(start) { land[it] != Terrain.WATER }
            val dry = (0 until CELLS).filter { steps[it] >= 0 && it !in kept }
            if (dry.size < (CELLS - kept.size) * 35 / 100) return null
            // Land cut off by the sea is an island if it is big enough, and sinks if not.
            val islands = mutableSetOf<Int>()
            for (cell in 0 until CELLS) if (steps[cell] < 0 && land[cell] != Terrain.WATER && cell !in islands && cell !in kept) {
                val near = stepsTo(cell) { land[it] != Terrain.WATER }
                val island = (0 until CELLS).filter { near[it] >= 0 }
                if (island.size >= 5) islands += island else for (it in island) land[it] = Terrain.WATER
            }
            if (islands.size < 20) return null

            val homes = mutableListOf<Int>()
            for (cell in dry.shuffled(random)) {
                if (homes.size == tribes) break
                val livable = around(cell, 1).count { land[it] != Terrain.WATER } >= 6
                if (livable && (homes + others).all { distance(it, cell) >= 8 }) homes += cell
            }
            if (homes.size < tribes) return null
            // Islands get more than their share, so that sailing there is worth it.
            val spots = islands.shuffled(random).take(12) + dry.filter { cell -> distance(cell, start) > 1 && cell !in homes }.shuffled(random).take(finds - 12)
            return Wild(land, homes, spots
                .withIndex().associateTo(mutableMapOf()) { (i, cell) -> cell to Find.entries[i % Find.entries.size] })
        }

        // === SECTION: Loading ===

        /** Null if [saved] is damaged or from an older version. */
        fun load(saved: String, random: Random = Random): Game? = try {
            val parts = saved.split(";").let { if (it[0] == "3") grow(it, random) else it }
                // Version 4 had no way to make peace.
                .let { if (it[0] == "4") listOf("5") + it.drop(1) + List(TRIBES + 1) { NEW_ANGER }.joinToString(",") else it }
                // Version 5 had no fights between tribes.
                .let { if (it[0] == "5") listOf("6") + it.drop(1) + List(TRIBES + 1) { 0 }.joinToString(",") else it }
                // Version 6 had four buildings, each with its own field, and no way to win.
                .let { if (it[0] == "6") listOf("7") + it.subList(1, 6) + oneFieldForBuildings(it[6]) + it.drop(7) + "0" else it }
                // In version 7 cities didn't decide for themselves, no tribe could win, and there was one level.
                .let {
                    if (it[0] == "7") listOf(SAVE_VERSION) + it.subList(1, 6) + rows(it[6], 10).joinToString(" ") { city -> (city + 0).joinToString(",") } +
                        it.subList(7, 12) + (if (it[12] == "1") "0" else "-1") + "0,${Level.NORMAL.ordinal}" else it
                }
            require(parts.size == 14 && parts[0] == SAVE_VERSION)
            fun cell(value: Int) = value.also { require(it in 0 until CELLS) }
            fun owner(value: Int) = value.also { require(it in 0..TRIBES) }
            fun health(value: Int) = value.also { require(it in 1..MAX_HEALTH) }
            fun flags(value: String, size: Int) = BooleanArray(size) { value[it] == '1' }.also { require(value.length == size) }

            val terrain = parts[2].map { Terrain.entries[it.digitToInt()] }
            require(terrain.size == CELLS)
            val (tech, points) = rows(parts[9], 2).single()
            val (leader, level) = rows(parts[13], 2).single()
            Game(
                terrain, flags(parts[3], CELLS), flags(parts[4], TRIBES + 1),
                rows(parts[10], TRIBES + 1).single().map { anger -> anger.also { require(it in 0..OLD_ANGER) } }.toIntArray(),
                rows(parts[11], TRIBES + 1).single().map { owner(it) }.toIntArray(),
                parts[5].split(",").filter { it.isNotEmpty() }.mapTo(mutableSetOf()) { Tech.entries[it.toInt()] },
                rows(parts[6], 11).mapTo(mutableListOf()) {
                    City(it[0].also { id -> require(id >= 0) }, owner(it[1]), cell(it[2]), it[3], it[4], it[5],
                        if (it[6] < 0) null else Build.entries[it[6]],
                        Build.entries.filterTo(mutableSetOf()) { build -> build.isBuilding && it[7] shr build.ordinal and 1 == 1 }, health(it[8]), it[9] == 1, it[10] == 1)
                },
                rows(parts[7], 8).mapTo(mutableListOf()) {
                    Piece(Kind.entries[it[0]], owner(it[1]), cell(it[2]), it[3], if (it[4] == -1) -1 else cell(it[4]),
                        it[5] == 1, health(it[6]), it[7] == 1, it[5] == 2)
                },
                rows(parts[8], 2).associateTo(mutableMapOf()) { cell(it[0]) to Find.entries[it[1]] },
                if (tech < 0) null else Tech.entries[tech], points, parts[1].toInt(), parts[12].toInt().let { if (it == -1) null else owner(it) }, owner(leader), Level.entries[level], random,
            )
        } catch (_: RuntimeException) {
            null
        }

        private fun rows(value: String, size: Int) = value.split(" ").filter { it.isNotEmpty() }
            .map { row -> row.split(",").map { it.toInt() }.also { require(it.size == size) } }

        private fun oneFieldForBuildings(cities: String) = rows(cities, 13).joinToString(" ") { city ->
            val buildings = listOf(Build.GRANARY, Build.WORKSHOP, Build.LIBRARY, Build.WALLS).filterIndexed { i, _ -> city[7 + i] == 1 }
            (city.take(7) + buildings.sumOf { 1 shl it.ordinal } + city.drop(11)).joinToString(",")
        }

        /** Version 3 worlds were 24 x 24 with three tribes. They become the middle of a bigger one, with three more tribes around. */
        private fun grow(parts: List<String>, random: Random): List<String> {
            require(parts.size == 10)
            val old = 24
            fun move(cell: Int) = if (cell < 0) -1 else (cell / old + (SIZE - old) / 2) * SIZE + cell % old + (SIZE - old) / 2
            val kept = parts[2].withIndex().associate { (cell, terrain) -> move(cell) to Terrain.entries[terrain.digitToInt()] }
            require(kept.size == old * old && parts[3].length == old * old && parts[4].length == 4)
            val seen = BooleanArray(CELLS)
            parts[3].forEachIndexed { cell, flag -> seen[move(cell)] = flag == '1' }
            val builds = listOf(Build.SCOUT, Build.WARRIOR, Build.SETTLER, Build.GRANARY, Build.WORKSHOP, Build.GATHER)
            val cities = rows(parts[6], 11).map {
                // Names go by number, and the new tribes' cities come before the player's.
                listOf(if (it[0] < 3) it[0] else it[0] + 3, it[1], move(it[2]), it[3], it[4], it[5],
                    if (it[6] < 0) -1 else builds[it[6]].ordinal, it[7], it[8], 0, 0, it[9], it[10])
            }
            val pieces = rows(parts[7], 8).map { listOf(it[0], it[1], move(it[2]), it[3], move(it[4]), it[5], it[6], it[7]) }
            val homes = cities.map { it[2] }
            var wild: Wild? = null
            while (wild == null) wild = wild(random, kept, homes.firstOrNull() ?: pieces[0][2], homes, 3, 35)
            val people = minOf(6, 2 + parts[1].toInt() / 8)
            fun List<List<Int>>.text() = joinToString(" ") { it.joinToString(",") }
            return listOf(
                "4", parts[1], wild.land.joinToString("") { it.ordinal.toString() }, flags(seen),
                parts[4] + (4..TRIBES).joinToString("") { if (it in HOSTILE) "1" else "0" }, parts[5],
                (cities + wild.homes.mapIndexed { i, cell -> listOf(i + 3, i + 4, cell, people, 0, 0, -1, 0, 0, 0, 0, MAX_HEALTH, 0) }).text(),
                (pieces + wild.homes.mapIndexed { i, cell -> listOf(Kind.WARRIOR.ordinal, i + 4, cell, 1, -1, 0, MAX_HEALTH, 0) }).text(),
                (rows(parts[8], 2).map { listOf(move(it[0]), it[1]) } + wild.finds.map { listOf(it.key, it.value.ordinal) }).text(),
                parts[9],
            )
        }

        private fun bit(value: Boolean) = if (value) 1 else 0
        private fun flags(values: BooleanArray) = values.joinToString("") { if (it) "1" else "0" }

        // === SECTION: Map helpers ===

        /** In king's moves: diagonal cells are next to each other. */
        fun distance(a: Int, b: Int) = maxOf(abs(a / SIZE - b / SIZE), abs(a % SIZE - b % SIZE))

        private fun around(center: Int, radius: Int) = buildList {
            for (row in maxOf(0, center / SIZE - radius)..minOf(SIZE - 1, center / SIZE + radius)) {
                for (col in maxOf(0, center % SIZE - radius)..minOf(SIZE - 1, center % SIZE + radius)) add(row * SIZE + col)
            }
        }

        private inline fun eachNeighbor(cell: Int, action: (Int) -> Unit) {
            if (cell >= SIZE) action(cell - SIZE)
            if (cell < CELLS - SIZE) action(cell + SIZE)
            if (cell % SIZE > 0) action(cell - 1)
            if (cell % SIZE < SIZE - 1) action(cell + 1)
        }

        private fun neighbors(cell: Int) = buildList(4) { eachNeighbor(cell) { add(it) } }

        /** Steps from every cell to [target], -1 where there is no way. Cells further than [from] may be left out. */
        private inline fun stepsTo(target: Int, from: Int = -1, passable: (Int) -> Boolean): IntArray {
            val steps = IntArray(CELLS) { -1 }
            if (!passable(target)) return steps
            steps[target] = 0
            val queue = IntArray(CELLS)
            queue[0] = target
            var head = 0
            var tail = 1
            while (head < tail && (from < 0 || steps[from] < 0)) {
                val cell = queue[head++]
                eachNeighbor(cell) { next ->
                    if (steps[next] < 0 && passable(next)) {
                        steps[next] = steps[cell] + 1
                        queue[tail++] = next
                    }
                }
            }
            return steps
        }
    }
}
