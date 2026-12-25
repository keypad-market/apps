package io.github.djmcc34.longdawn

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CELLS = SIZE * SIZE

class GameTest {
    private fun at(row: Int, col: Int) = row * SIZE + col

    /** All grass and explored, except a wall of water in column 5 that is open in the bottom row. Tribe 3 is at war. */
    private fun world(
        pieces: String = "", cities: String = "", finds: String = "", war: String = "0001000", techs: String = "", rivals: String = "0,0,0,0,0,0,0", anger: Int = 9, random: Random = Random(1),
    ) = Game.load(
        "6;1;" + (0 until CELLS).joinToString("") { if (it % SIZE == 5 && it / SIZE < SIZE - 1) "3" else "0" } +
            ";" + "1".repeat(CELLS) + ";$war;$techs;$cities;$pieces;$finds;-1,0;" + List(TRIBES + 1) { anger }.joinToString(",") + ";$rivals", random,
    )!!

    private fun piece(kind: Kind, owner: Int, cell: Int, health: Int = 3) = "${kind.ordinal},$owner,$cell,${kind.moves},-1,0,$health,0"
    private fun city(owner: Int, cell: Int, people: Int = 1, health: Int = 3) = "$owner,$owner,$cell,$people,0,0,-1,0,0,0,0,$health,0"

    /** Always rolls [value]: 0 lets the attacker win, a high one the defender. */
    private class Fixed(private val value: Int) : Random() {
        override fun nextBits(bitCount: Int) = 0
        override fun nextInt(until: Int) = minOf(value, until - 1)
    }

    @Test fun newMapsAreFair() {
        for (seed in 0 until 100) {
            val game = Game.new(Random(seed))
            val land = game.save().split(";")[2]
            assertEquals(listOf(Kind.SETTLER, Kind.SCOUT), game.myPieces.map { it.kind })
            assertEquals((1..TRIBES).toList(), game.cities.map { it.owner })
            val start = game.myPieces[0].cell
            for (home in game.cities) {
                assertTrue(Game.distance(home.cell, start) >= 7)
                assertTrue(land[home.cell] != '3')
            }
            assertEquals(listOf(3, 5), (1..TRIBES).filter { game.atWar(it) })
        }
    }

    @Test fun walksAroundWaterOverSeveralTurns() {
        val game = world(piece(Kind.SCOUT, 0, at(SIZE - 2, 4)))
        val scout = game.pieces.single()
        assertTrue(game.send(scout, at(SIZE - 2, 6)))
        assertEquals(at(SIZE - 1, 5), scout.cell)
        assertFalse(scout.idle)
        game.endTurn()
        assertEquals(at(SIZE - 2, 6), scout.cell)
        assertEquals(-1, scout.target)
        assertFalse(game.send(scout, at(3, 5)))
        assertFalse(game.send(scout, scout.cell))
    }

    @Test fun severalCitiesButNotTooClose() {
        val game = world(piece(Kind.SETTLER, 0, at(10, 10)) + " " + piece(Kind.SETTLER, 0, at(10, 12)) + " " + piece(Kind.SETTLER, 0, at(10, 13)))
        val (first, close, far) = game.pieces.toList()
        assertNotNull(game.foundCity(first))
        assertNull(game.foundCity(close))
        assertNotNull(game.foundCity(far))
        assertEquals(2, game.myCities.map { it.id }.toSet().size)
        assertEquals(listOf(close), game.pieces)
    }

    @Test fun settlersTakeAPersonAlong() {
        val game = world(cities = city(0, at(10, 10)))
        val city = game.cities.single()
        assertFalse(Build.SETTLER in game.choices(city))
        city.people = 3
        assertTrue(Build.SETTLER in game.choices(city))
        city.building = Build.SETTLER
        city.work = Build.SETTLER.cost - 1
        game.endTurn()
        assertEquals(2, city.people)
        assertEquals(Kind.SETTLER, game.pieces.single().kind)
        assertNull(city.building)
    }

    @Test fun researchHelpsAllCitiesAndIsDoneOnce() {
        val game = world(cities = city(0, at(10, 10)) + " " + city(0, at(15, 15)))
        val food = game.foodPerTurn(game.cities[1])
        game.endTurn()
        assertEquals("nothing chosen, nothing learned", 0, game.points)
        game.research = Tech.FARMING
        var turns = game.turnsToLearn
        assertEquals(20, turns) // 40 points from two people
        while (turns-- > 0) {
            assertTrue(game.techs.isEmpty())
            for (city in game.cities) city.people = 1
            game.endTurn()
        }
        for (city in game.cities) city.people = 1
        assertEquals(food + 1, game.foodPerTurn(game.cities[1]))
        assertNull(game.research)
        assertEquals(Tech.FARMING, game.news.single().tech)
        assertFalse(Tech.FARMING in game.learnable)
        assertEquals(70, game.techCost)
    }

    @Test fun workDoesNotSpeedUpResearch() {
        val game = world(cities = city(0, at(10, 10)))
        game.research = Tech.MINING
        val turns = game.turnsToLearn
        game.cities.single().buildings += Build.WORKSHOP
        game.cities.single().work = 1000
        assertEquals(turns, game.turnsToLearn)
    }

    @Test fun stoppedUnitsCanBeSentElsewhereWithoutExtraMoves() {
        val game = world(piece(Kind.WARRIOR, 0, at(10, 10)))
        val warrior = game.pieces.single()
        game.send(warrior, at(10, 15))
        warrior.target = -1
        assertTrue(game.send(warrior, at(10, 8)))
        assertEquals(at(10, 11), warrior.cell)
        game.endTurn()
        assertEquals(at(10, 10), warrior.cell)
    }

    @Test fun unitsOnATileTravelTogether() {
        val home = at(10, 10)
        val game = world(List(3) { piece(Kind.WARRIOR, 0, home) }.joinToString(" ") + " " + piece(Kind.SCOUT, 0, home) + " " + piece(Kind.WARRIOR, 0, at(10, 11)))
        val (guard, a, b) = game.pieces.toList()
        assertEquals(listOf(guard, a, b), game.mates(a))
        guard.waiting = true
        val group = game.mates(a)
        assertEquals(listOf(a, b), group)
        for (piece in group) game.send(piece, at(10, 14))
        repeat(3) {
            assertEquals(a.cell, b.cell)
            game.endTurn()
        }
        assertEquals(at(10, 14), a.cell)
        game.endTurn()
        assertEquals(listOf(a, b), game.mates(a))
        assertEquals(home, guard.cell)
    }

    @Test fun differentKindsCanGoTogetherButGuardsStay() {
        val home = at(10, 10)
        val game = world(listOf(Kind.WARRIOR, Kind.SPEARMAN, Kind.CATAPULT, Kind.WARRIOR).joinToString(" ") { piece(it, 0, home) } + " " + piece(Kind.WARRIOR, 0, at(10, 11)))
        val (warrior, spearman, catapult, guard) = game.pieces.toList()
        guard.guard = true
        assertEquals(listOf(warrior, spearman, catapult), game.company(spearman))
        assertEquals(listOf(spearman), game.mates(spearman))
        assertTrue("only cities fear a catapult", game.strength(catapult, at(10, 12)) < game.strength(warrior, at(10, 12)))
        for (piece in game.company(warrior)) game.send(piece, at(10, 12))
        repeat(2) { game.endTurn() }
        assertEquals(List(3) { at(10, 12) }, listOf(warrior, spearman, catapult).map { it.cell })
        assertEquals(home, guard.cell)
    }

    @Test fun tellsHowManyOfTheSameKindStayBehind() {
        val home = at(10, 10)
        val game = world(List(3) { piece(Kind.WARRIOR, 0, home) }.joinToString(" ") + " " + piece(Kind.SCOUT, 0, home) + " " + piece(Kind.WARRIOR, 0, at(10, 11)))
        val (tired, guard, ready) = game.pieces.toList()
        assertEquals(0, game.resting(ready))
        tired.moves = 0
        guard.guard = true
        assertEquals(2, game.resting(ready))
        game.endTurn()
        assertEquals("only the guard", 1, game.resting(ready))
    }

    @Test fun guardsNeverAskForOrdersAndSurviveSaving() {
        val game = world(piece(Kind.WARRIOR, 0, at(10, 10), health = 2) + " " + piece(Kind.WARRIOR, 0, at(10, 10)))
        val (guard, other) = game.pieces.toList()
        guard.guard = true
        game.endTurn()
        assertFalse(guard.idle)
        assertEquals("guards heal", 3, guard.health)
        assertEquals(listOf(other), game.mates(other))
        val loaded = Game.load(game.save())!!
        assertEquals(listOf(true, false), loaded.pieces.map { it.guard })
        assertEquals(listOf(false, true), loaded.pieces.map { it.idle })
        assertEquals(game.save(), loaded.save())
    }

    @Test fun groupAttacksOneAfterAnotherAndMovesIn() {
        val home = at(10, 11)
        val game = world(
            List(5) { piece(Kind.WARRIOR, 0, at(10, 10)) }.joinToString(" ") + " " + piece(Kind.WARRIOR, 3, home, health = 1),
            cities = city(3, home, people = 4, health = 2), random = Fixed(0),
        )
        // One hit for the guard, two for the city, and the last two walk in.
        for (piece in game.mates(game.myPieces[0])) assertTrue(game.send(piece, home))
        assertEquals(0, game.cityAt(home)!!.owner)
        assertEquals(5, game.pieces.size)
        assertEquals(3, game.myPieces.count { it.cell == home })
    }

    @Test fun oldSmallWorldsBecomeTheMiddleOfABigOne() {
        fun old(row: Int, col: Int) = row * 24 + col
        fun new(row: Int, col: Int) = at(row + 12, col + 12)
        val land = (0 until 24 * 24).map { it % 3 }.joinToString("")
        val cities = "0,1,${old(2, 2)},2,0,0,-1,0,0,3,0 1,2,${old(2, 20)},2,0,0,-1,0,0,3,0 2,3,${old(20, 2)},2,0,0,5,0,0,3,0 " +
            "3,0,${old(12, 12)},4,7,8,1,1,0,2,0 4,0,${old(20, 20)},4,7,8,5,1,0,2,0"
        val v3 = "3;38;$land;" + "1".repeat(24) + "0".repeat(23 * 24) + ";0011;2,0;$cities;2,0,${old(12, 13)},0,${old(0, 0)},0,1,0;${old(5, 5)},2;1,55"
        val game = Game.load(v3, Random(1))!!
        assertEquals(listOf(new(12, 12), new(20, 20)), game.myCities.map { it.cell })
        assertEquals(listOf(6, 7), game.myCities.map { it.id })
        assertEquals(listOf(Build.WARRIOR, Build.GATHER), game.myCities.map { it.building })
        assertEquals(listOf(new(12, 13), new(0, 0), 1), game.myPieces.single().let { listOf(it.cell, it.target, it.health) })
        assertEquals((1..TRIBES).toSet(), game.cities.map { it.owner }.toSet() - PLAYER)
        assertEquals(listOf(2, 3, 5), (1..TRIBES).filter { game.atWar(it) })
        assertEquals(setOf(Tech.BRONZE, Tech.FARMING), game.techs)
        assertEquals(listOf(38, 55), listOf(game.turn, game.points))
        assertEquals((0 until 24).map { new(0, it) }, (0 until CELLS).filter { game.isSeen(it) })
        val saved = game.save()
        for (cell in 0 until 24 * 24) assertEquals(land[cell], saved.split(";")[2][new(cell / 24, cell % 24)])
        assertEquals(saved, Game.load(saved)!!.save())
    }

    @Test fun version4WorldsCanMakePeaceLater() {
        val now = Game.new(Random(1)).save().split(";")
        // Cities had a field for each of four buildings, all missing here.
        val cities = now[6].split(" ").joinToString(" ") { it.split(",").let { city -> city.take(7) + "0,0,0,0" + city.subList(8, 10) }.joinToString(",") }
        val game = Game.load((listOf("4") + now.subList(1, 6) + cities + now.subList(7, 10)).joinToString(";"))!!
        assertTrue(game.atWar(3))
        assertFalse(game.wantsPeace(3))
        assertEquals(now.subList(0, 10), game.save().split(";").subList(0, 10))
    }

    @Test fun warsEndWhenTheTribeHasHadEnough() {
        // Behind the water, so nobody fights.
        val game = world(cities = city(3, at(10, 2)))
        game.askForPeace(3)
        assertEquals(Event.REFUSED, game.news.single().event)
        repeat(8) { game.endTurn() }
        assertFalse(game.wantsPeace(3))
        game.endTurn()
        assertTrue(game.wantsPeace(3))
        assertEquals(1, game.news.count { it.event == Event.WANT_PEACE })
        assertTrue(Game.load(game.save())!!.wantsPeace(3))
        game.askForPeace(3)
        assertFalse(game.atWar(3))
    }

    @Test fun neighborsBreakThePeaceOnlyAfterTheTruce() {
        val near = city(0, at(10, 10)) + " " + city(1, at(10, 16))
        for ((cities, breaks) in listOf(near to true, city(0, at(10, 10)) + " " + city(1, at(10, 30)) to false)) {
            val game = world(cities = cities, war = "0000000", anger = 3, random = Fixed(0))
            repeat(3) {
                game.endTurn()
                assertFalse(game.atWar(1))
            }
            game.endTurn()
            assertEquals(breaks, game.atWar(1))
            assertEquals(breaks, game.news.any { it.event == Event.DECLARED_WAR })
        }
    }

    @Test fun onlyRivalTribesFightEachOther() {
        for ((rivals, owner) in listOf("0,2,0,0,0,0,0" to 1, "0,0,0,0,0,0,0" to 2)) {
            val home = at(10, 12)
            val game = world(piece(Kind.SWORDSMAN, 1, at(10, 11)), city(2, home, people = 3, health = 1), war = "0000000", rivals = rivals, random = Fixed(1))
            repeat(2) { game.endTurn() } // the city heals a point before the first attack
            assertEquals(owner, game.cityAt(home)!!.owner)
            assertEquals(if (owner == 1) listOf(Event.TRIBE_TOOK_CITY) else listOf(), game.news.map { it.event })
            assertEquals(game.save(), Game.load(game.save())!!.save())
        }
    }

    @Test fun attackingAgainEndsTheOffer() {
        val game = world(piece(Kind.WARRIOR, 0, at(10, 10)), city(3, at(10, 11)), random = Fixed(99))
        repeat(9) { game.endTurn() }
        assertTrue(game.wantsPeace(3))
        assertTrue(game.send(game.myPieces.single(), at(10, 11)))
        assertFalse(game.wantsPeace(3))
        assertTrue(game.atWar(3))
    }

    @Test fun tribesSpreadAndGuardTheirCities() {
        for (seed in 0 until 10) {
            val game = Game.new(Random(seed))
            repeat(150) { game.endTurn() }
            assertTrue("seed $seed: ${game.cities.size}", game.cities.size >= 12)
            val cells = game.cities.map { it.cell }
            for (a in cells) for (b in cells) assertTrue(a == b || Game.distance(a, b) >= 3)
            val guarded = game.cities.count { city -> game.pieces.any { it.cell == city.cell && it.kind.fights } }
            assertTrue("seed $seed: $guarded of ${cells.size} guarded", guarded >= cells.size - 2)
        }
    }

    @Test fun boatsCarryFourUnitsAcrossTheWater() {
        // The water is column 5.
        val sea = at(10, 5)
        val game = world(piece(Kind.BOAT, 0, sea) + (1..5).joinToString("") { " " + piece(Kind.WARRIOR, 0, at(10, 4)) })
        val boat = game.pieces[0]
        val group = game.mates(game.pieces[1])
        assertEquals(listOf(true, true, true, true, false), group.map { game.send(it, sea) })
        assertFalse(game.send(group[4], at(11, 5)))
        assertEquals(4, game.aboard(sea).size)
        assertTrue("passengers sleep", game.aboard(sea).none { it.idle })
        game.endTurn()
        assertFalse("ships stay off the land", game.send(boat, at(10, 6)))
        assertTrue(game.send(boat, at(13, 5)))
        assertEquals(4, game.aboard(at(13, 5)).size)
        val passengers = game.aboard(at(13, 5))
        for (it in passengers) {
            it.guard = false
            assertTrue(game.send(it, at(13, 7)))
        }
        assertEquals(List(4) { at(13, 6) }, passengers.map { it.cell })
        game.endTurn()
        assertEquals(List(4) { at(13, 7) }, passengers.map { it.cell })
        assertEquals(at(13, 5), boat.cell)
    }

    @Test fun boatsAreBuiltAtTheWaterAndBringPassengersHome() {
        val game = world(piece(Kind.BOAT, 0, at(11, 5)) + " " + piece(Kind.SETTLER, 0, at(11, 5)), city(0, at(10, 6)) + " " + city(0, at(10, 10)))
        game.techs += Tech.SAILING
        assertEquals(listOf(true, false), game.cities.map { Build.BOAT in game.choices(it) })
        val (boat, settler) = game.pieces.toList()
        assertFalse(game.canFound(settler))
        assertTrue(game.send(boat, at(10, 6)))
        assertEquals(listOf(at(10, 6), at(10, 6)), listOf(boat.cell, settler.cell))
    }

    @Test fun warshipsFightButDoNotTakeCities() {
        val home = at(10, 6)
        val game = world(piece(Kind.WARSHIP, 0, at(10, 5)) + " " + piece(Kind.WARRIOR, 3, home, health = 1), city(3, home, health = 2), random = Fixed(0))
        val ship = game.pieces[0]
        repeat(4) {
            game.send(ship, home)
            ship.moves = 1
        }
        assertEquals(listOf(ship), game.pieces)
        assertEquals(listOf(3, 1), game.cityAt(home)!!.let { listOf(it.owner, it.health) })
        assertEquals(at(10, 5), ship.cell)
    }

    @Test fun theSeaGoesAllTheWayAround() {
        for (seed in 0 until 30) {
            val land = Game.new(Random(seed)).save().split(";")[2]
            for (i in 0 until SIZE) for (cell in listOf(at(0, i), at(SIZE - 1, i), at(i, 0), at(i, SIZE - 1))) assertEquals('3', land[cell])
        }
    }

    @Test fun technologiesUnlockThings() {
        val game = world(cities = city(0, at(10, 10)))
        val city = game.cities.single()
        assertFalse(Tech.IRON in game.learnable)
        assertFalse(Build.SWORDSMAN in game.choices(city))
        game.techs += listOf(Tech.BRONZE, Tech.MINING)
        assertTrue(Tech.IRON in game.learnable)
        game.techs += Tech.IRON
        city.building = Build.SWORDSMAN
        city.work = Build.SWORDSMAN.cost
        game.endTurn()
        assertEquals(Kind.SWORDSMAN, game.pieces.single().kind)
        // Everything can be learned in the end.
        while (game.learnable.isNotEmpty()) game.techs += game.learnable.first()
        assertEquals(Tech.entries.toSet(), game.techs)
    }

    @Test fun librariesAndWalls() {
        val game = world(cities = city(0, at(10, 10)))
        game.techs += listOf(Tech.WRITING, Tech.MASONRY)
        val city = game.cities.single()
        for (build in listOf(Build.LIBRARY, Build.WALLS)) {
            assertTrue(build in game.choices(city))
            city.building = build
            city.work = build.cost
            game.endTurn()
            assertFalse(build in game.choices(city))
        }
        assertEquals(city.people + 3, game.pointsPerTurn)
        assertEquals(listOf(true, true), Game.load(game.save())!!.cities.single().let { listOf(Build.LIBRARY in it.buildings, Build.WALLS in it.buildings) })
    }

    @Test fun theBestDefenderAndTheWallsCount() {
        // A roll of 5 beats an attack of 5, but not a catapult's 8 on a city.
        for ((kind, hurt) in listOf(Kind.SWORDSMAN to true, Kind.CATAPULT to false)) {
            val home = at(10, 11)
            val game = world(piece(kind, 0, at(10, 10)) + " " + piece(Kind.ARCHER, 3, home) + " " + piece(Kind.SPEARMAN, 3, home),
                city(3, home), random = Fixed(5))
            assertEquals(Kind.SPEARMAN, game.tribePieceAt(home)!!.kind)
            game.send(game.pieces[0], home)
            assertEquals(if (hurt) listOf(2, 3, 3) else listOf(3, 3, 2), game.pieces.map { it.health })
        }
    }

    @Test fun findsRewardTheNearestCity() {
        val finds = Find.entries.joinToString(" ") { "${at(10, 11 + it.ordinal)},${it.ordinal}" }
        val game = world(piece(Kind.SCOUT, 0, at(10, 10)), city(0, at(12, 10)), finds)
        val city = game.cities.single()
        assertTrue(game.hasFind(at(10, 11)))
        game.send(game.pieces.single(), at(10, 12))
        assertEquals(listOf(10, 10), listOf(city.food, city.work))
        assertFalse(game.hasFind(at(10, 11)))
        repeat(2) {
            game.endTurn()
            game.send(game.pieces.first(), at(10, 14 + it))
        }
        assertEquals(Find.entries.size, game.news.size)
        assertEquals(1, game.pieces.count { it.kind == Kind.WARRIOR })
    }

    @Test fun findsBeforeTheFirstCityStillGiveSomething() {
        val game = world(piece(Kind.SCOUT, 0, at(10, 10)), finds = "${at(10, 11)},0")
        game.send(game.pieces.single(), at(10, 11))
        assertEquals(Event.FOUND_MAP, game.news.single().event)
    }

    @Test fun takingACity() {
        val home = at(10, 11)
        val game = world(piece(Kind.WARRIOR, 0, at(10, 10)) + " " + piece(Kind.WARRIOR, 1, home), city(1, home, people = 3), war = "0000000", random = Fixed(0))
        val warrior = game.pieces[0]
        var rounds = 0
        while (game.cities.single().owner != PLAYER) {
            assertTrue(game.send(warrior, home))
            assertTrue(game.atWar(1))
            assertTrue(rounds++ < 20)
            if (warrior.cell != home) game.endTurn()
        }
        assertEquals(6, rounds) // three for the guard, three for the city
        assertEquals(home, warrior.cell)
        assertEquals(listOf(warrior), game.pieces)
        assertEquals(Event.WE_TOOK_CITY, game.news.last().event)
    }

    @Test fun losingAFight() {
        val game = world(piece(Kind.WARRIOR, 0, at(10, 10), health = 1) + " " + piece(Kind.WARRIOR, 3, at(10, 11)), random = Fixed(99))
        game.send(game.pieces[0], at(10, 11))
        assertEquals(3, game.pieces.single().owner)
        assertEquals(Event.WE_DIED, game.news.single().event)
        assertTrue(game.isLost)
    }

    @Test fun onlyWarriorsAttack() {
        val game = world(piece(Kind.SCOUT, 0, at(10, 10)) + " " + piece(Kind.WARRIOR, 1, at(10, 11)))
        assertFalse(game.send(game.pieces[0], at(10, 11)))
        assertFalse(game.atWar(1))
    }

    @Test fun onlyTribesAtWarAttack() {
        for (tribe in listOf(1, 3)) {
            val game = world(piece(Kind.SCOUT, 0, at(10, 10)) + " " + piece(Kind.WARRIOR, tribe, at(10, 13)), random = Fixed(0))
            repeat(6) { game.endTurn() }
            assertEquals("tribe $tribe", tribe == 3, game.isLost)
        }
    }

    @Test fun wholeGamesKeepTheRules() {
        for (seed in 0 until 40) {
            val random = Random(seed)
            var game = Game.new(random)
            repeat(150) { turn ->
                for (piece in game.myPieces) {
                    if (piece !in game.pieces || !piece.idle) continue
                    if (piece.kind == Kind.SETTLER && game.foundCity(piece) != null) continue
                    game.send(piece, random.nextInt(CELLS))
                }
                for (city in game.myCities) if (city.building == null) city.building = game.choices(city).random(random)
                if (game.research == null) game.research = game.learnable.randomOrNull(random)
                for (tribe in 1..TRIBES) if (game.wantsPeace(tribe) && random.nextInt(10) == 0) game.askForPeace(tribe)
                game.endTurn()
                game.news.clear()
                val land = game.save().split(";")[2]
                for (piece in game.pieces) {
                    val here = game.pieces.filter { it.cell == piece.cell }
                    if (land[piece.cell] == '3') assertTrue("nobody swims", here.count { !it.kind.sails } <= ROOM * here.count { it.kind == Kind.BOAT })
                    else assertTrue("no ships on land", !piece.kind.sails || game.cityAt(piece.cell) != null)
                    assertTrue("seed $seed turn $turn: two owners in one place", game.pieces.none { it.cell == piece.cell && it.owner != piece.owner })
                    assertTrue(game.cityAt(piece.cell).let { it == null || it.owner == piece.owner })
                }
                assertTrue(game.cities.all { it.people in 1..MORE_PEOPLE && it.health in 1..MAX_HEALTH })
                if (turn % 10 == 0) {
                    val saved = game.save()
                    game = Game.load(saved, random)!!
                    assertEquals(saved, game.save())
                }
            }
        }
    }

    @Test fun oldCitiesKeepTheirBuildings() {
        val game = world(cities = "0,0,${at(10, 10)},4,7,8,2,1,0,1,1,2,1")
        val city = game.cities.single()
        assertEquals(setOf(Build.GRANARY, Build.LIBRARY, Build.WALLS), city.buildings)
        assertEquals(listOf(4, 7, 8, 2), listOf(city.people, city.food, city.work, city.health))
        assertEquals(Build.WARRIOR, city.building)
        assertTrue(city.hit)
        assertFalse(game.won)
        city.buildings += Build.AQUEDUCT
        assertEquals(city.buildings, Game.load(game.save())!!.cities.single().buildings)
    }

    @Test fun tooManyUnitsEatAndThenLeave() {
        // One city feeds ten units; settlers don't count.
        val crowd = List(10) { piece(Kind.WARRIOR, 0, at(20, 20)) } + piece(Kind.SCOUT, 0, at(20, 20)) + piece(Kind.SETTLER, 0, at(20, 20))
        val game = world(crowd.joinToString(" "), city(0, at(10, 10)))
        val city = game.cities.single()
        assertEquals(listOf(11, 10), listOf(game.army, game.fedFree))
        assertEquals(listOf(2, 1), listOf(game.foodForArmy(city), game.foodPerTurn(city)))
        game.endTurn()
        assertEquals(listOf(1, 12), listOf(city.food, game.pieces.size))
        game.pieces += Piece(Kind.WARRIOR, PLAYER, at(20, 20))
        assertEquals(-1, game.foodPerTurn(city))
        game.endTurn()
        assertEquals("nobody leaves while there is food", listOf(0, 13), listOf(city.food, game.pieces.size))
        game.endTurn()
        assertEquals("the scout is the cheapest", listOf(0, 12), listOf(game.pieces.count { it.kind == Kind.SCOUT }, game.pieces.size))
        assertEquals(listOf(Event.HUNGRY), game.news.map { it.event })
        city.buildings += Build.MARKET
        assertEquals(0, game.foodForArmy(city))
    }

    @Test fun loadedBoatsCannotBeDismissed() {
        val game = world(piece(Kind.BOAT, 0, at(10, 5)) + " " + piece(Kind.WARRIOR, 0, at(10, 5)))
        val (boat, warrior) = game.pieces.toList()
        game.dismiss(boat)
        assertEquals(2, game.pieces.size)
        game.dismiss(warrior)
        game.dismiss(boat)
        assertTrue(game.pieces.isEmpty())
    }

    @Test fun winningWithCitiesOrKnowledgeIsToldOnce() {
        fun mine(count: Int) = List(count) { city(0, at(10 + it / 6 * 4, 10 + it % 6 * 4)) }
        for ((cities, wins) in listOf(mine(11) to false, mine(12) to true, mine(12) + List(7) { city(1, at(30, 10 + it * 4)) } to false)) {
            val game = world(cities = cities.joinToString(" "), war = "0000000")
            repeat(2) { game.endTurn() }
            assertEquals(wins, game.won)
            assertEquals(if (wins) 1 else 0, game.news.count { it.event == Event.WON_CITIES })
            assertEquals(wins, Game.load(game.save())!!.won)
        }
        val game = world(cities = city(0, at(10, 10)))
        game.techs += Tech.entries
        game.endTurn()
        assertEquals(listOf(Event.WON_TECHS), game.news.map { it.event })
    }

    @Test fun shipsFightAtSeaAndTakeTheirPassengersDown() {
        val sea = at(10, 5)
        val game = world(piece(Kind.WARSHIP, 0, at(11, 5)) + " " + List(2) { piece(Kind.BOAT, 3, sea, health = 1) }.joinToString(" ") +
            List(5) { " " + piece(Kind.SPEARMAN, 3, sea) }.joinToString(""), random = Fixed(0))
        val ship = game.pieces[0]
        assertEquals("passengers don't fight", Kind.BOAT, game.tribePieceAt(sea)!!.kind)
        game.send(ship, sea)
        assertEquals("one boat holds four", listOf(1, 4), game.pieces.filter { it.owner == 3 }.let { tribe -> listOf(tribe.count { it.kind.sails }, tribe.count { !it.kind.sails }) })
        ship.moves = 1
        game.send(ship, sea)
        assertEquals(listOf(ship), game.pieces)
    }

    @Test fun tribesRaidAcrossTheSea() {
        // Column 5 is water, and its open end is too far away to walk around.
        val game = world(List(4) { piece(Kind.SWORDSMAN, 3, at(10, 4)) }.joinToString(" ") + " " + piece(Kind.BOAT, 3, at(10, 4)),
            city(3, at(10, 4)) + " " + city(0, at(20, 7)), anger = 40, random = Fixed(0))
        repeat(16) { game.endTurn() }
        assertEquals(3, game.cityAt(at(20, 7))!!.owner)
    }

    @Test fun version7WorldsKeepTheirResult() {
        val parts = world(cities = city(0, at(10, 10), people = 4)).save().split(";")
        for ((saved, won) in listOf("0" to false, "1" to true)) {
            val old = listOf("7") + parts.subList(1, 6) + parts[6].substringBeforeLast(",") + parts.subList(7, 12) + saved
            val game = Game.load(old.joinToString(";"))!!
            assertEquals(won, game.won)
            assertEquals(listOf(0, Level.NORMAL, 4, false), game.cities.single().let { listOf(game.leader, game.level, it.people, it.auto) })
        }
    }

    @Test fun oneTribeSetsOutToRuleTheWorld() {
        // Tribe 2 has the most cities. Turn 49, so the next one is when it starts.
        fun towns(count: Int) = List(count) { city(2, at(10 + it / 6 * 4, 10 + it % 6 * 4)) }.joinToString(" ")
        fun later(cities: String) = Game.load(world(cities = cities, war = "0000000").save().split(";").let { listOf(it[0], "49") + it.drop(2) }.joinToString(";"), Random(1))!!
        val game = later(towns(3) + " " + city(1, at(30, 10)) + " " + city(0, at(40, 40)))
        game.endTurn()
        assertEquals(2, game.leader)
        assertEquals(1, game.news.count { it.event == Event.LEADER && it.tribe == 2 })
        assertNull(game.winner)
        assertEquals(game.save(), Game.load(game.save())!!.save())
        for ((count, wins) in listOf(11 to false, 12 to true)) {
            val end = later(towns(count) + " " + city(0, at(40, 40)))
            repeat(2) { end.endTurn() }
            assertEquals(if (wins) 2 else null, end.winner.takeIf { end.townsOf(2) == count })
            assertEquals(if (wins) 1 else 0, end.news.count { it.event == Event.LEADER_WON })
            assertFalse(end.won)
        }
    }

    @Test fun citiesCanDecideForThemselves() {
        val game = world(cities = city(0, at(10, 10), people = 4))
        val city = game.cities.single()
        city.auto = true
        game.techs += listOf(Tech.WRITING, Tech.BRONZE)
        game.endTurn()
        assertEquals("first somebody to guard it", Build.SPEARMAN, city.building)
        repeat(60) { game.endTurn() }
        assertEquals(setOf(Build.GRANARY, Build.WORKSHOP, Build.LIBRARY), city.buildings)
        assertEquals(3, game.myPieces.size)
        assertTrue("its guards don't ask for orders", game.myPieces.all { it.guard && it.kind == Kind.SPEARMAN })
        assertEquals(Build.GATHER, city.building)
        assertTrue(Game.load(game.save())!!.cities.single().auto)
    }

    @Test fun levelsChangeHowFastTribesGrow() {
        val armies = Level.entries.map { level ->
            (0 until 6).sumOf { seed ->
                val game = Game.new(Random(seed), level)
                repeat(60) { game.endTurn() }
                assertEquals(level, Game.load(game.save())!!.level)
                game.pieces.count { it.owner != PLAYER } + game.cities.size
            }
        }
        assertEquals("$armies", armies.sorted(), armies)
        assertTrue("$armies", armies[0] < armies[1] && armies[1] < armies[2])
    }

    @Test fun damagedSavesAreRefused() {
        val saved = Game.new(Random(1)).save()
        assertNotNull(Game.load(saved))
        val oldVersion = "9;" + "0".repeat(100) + ";" + "0".repeat(100) + ";53,3,9,1,-1,1,0;1,53,2,-1,1"
        for (bad in listOf("", "x", oldVersion, saved.dropLast(2), "$saved;", saved.replaceFirst("8;", "8;x"), saved.replace(Regex("0,0,\\d+,1"), "0,0,$CELLS,1")))
            assertNull(bad, Game.load(bad))
    }
}
