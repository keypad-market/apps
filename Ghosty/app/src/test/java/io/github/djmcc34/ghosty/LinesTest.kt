package io.github.djmcc34.ghosty

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DAY = 24 * 3_600_000L

class LinesTest {
    // Unit tests run in the app module folder.
    private val lines = parseLines(File("src/main/assets/lines.txt").readText())

    private fun ghost(stat: Float = 80f, wearing: Item? = null, wins: Int = 0, sadMillis: Long = 0) = Pet(
        "Boo", GhostColor.MINT, Gender.GIRL, bornAt = 0, stat, stat, sadMillis, setOfNotNull(wearing), wearing, wins,
    )

    /** Every kind of ghost at every time of day. */
    private val moments = buildList {
        for (age in listOf(0L, DAY, 3 * DAY, 30 * DAY)) for (hour in 0..23) for (stat in listOf(10f, 45f, 80f))
            for (item in Item.entries + null) for (wins in 0..1) for (sad in listOf(0L, 7 * DAY)) {
                val pet = ghost(stat, item, wins, sad)
                add(pet.facts(age, hour, fast = false) to pet)
            }
    }

    @Test
    fun conditionsExist() {
        val known = moments.flatMap { it.first }.toSet() + "favorite"
        for (line in lines) assertTrue(line.toString(), known.containsAll(line.conditions))
        assertTrue(lines.filter { "favorite" in it.conditions }.all { it.situation == Situation.FED })
    }

    @Test
    fun everyLineCanBeSaid() {
        for (line in lines) {
            assertTrue(line.toString(), moments.any { (it.first + "favorite").containsAll(line.conditions) })
        }
    }

    @Test
    fun everyMomentHasEnoughLines() {
        val enough = mapOf(Situation.HELLO to 14, Situation.IDLE to 40, Situation.ASK to 15, Situation.WEAR to 3, Situation.BOSS to 7)
        for (facts in moments.map { it.first }.distinct()) for (situation in Situation.entries) {
            if (situation == Situation.WEAR && "dressed" !in facts) continue
            val count = lines.count { it.situation == situation && facts.containsAll(it.conditions) }
            assertTrue("$situation $facts: $count", count >= (enough[situation] ?: 8))
        }
    }

    @Test
    fun everyBlankIsFilled() {
        for (line in lines) for ((facts, pet) in moments) {
            if (!(facts + "favorite").containsAll(line.conditions)) continue
            if (line.situation == Situation.WEAR && pet.wearing == null) continue
            val meal = if (line.situation == Situation.FED) Food.HONEY else null
            val blanks = pet.blanks(3 * DAY, meal, 2, fast = false)
                .filter { it.key != "rooms" || line.situation == Situation.HOME || line.situation == Situation.BOSS }
            for (text in listOf(line.text) + line.answers.map { it.reply }) {
                assertFalse("$text $facts", fill(text, blanks).contains(Regex("[{}]")))
            }
        }
    }

    @Test
    fun questionsHaveTwoOrThreeMildAnswers() {
        for (line in lines) {
            if (line.situation == Situation.ASK) assertTrue(line.text, line.answers.size in 2..3)
            assertTrue(line.text, line.answers.all { it.happiness in -2..5 })
        }
    }

    @Test
    fun noLineIsThereTwice() {
        val texts = lines.flatMap { line -> listOf(line.text) + line.answers.map { it.reply } }
        assertEquals(texts.size, texts.toSet().size)
        assertTrue("${texts.size}", texts.size >= 300)
        assertEquals(lines.size, lines.map { it.text.hashCode() }.toSet().size)
    }

    @Test
    fun linesAreNotRepeatedWhileThereAreOthers() {
        var recent = emptyList<Int>()
        val facts = ghost().facts(3 * DAY, 12, fast = false)
        val said = List(40) {
            pickLine(lines, Situation.IDLE, facts, recent, Random(it))!!.also { line -> recent = remember(recent, line) }
        }
        assertEquals(40, said.toSet().size)
        // With only a few lines for a moment, the one from longest ago comes back.
        recent = emptyList()
        val sleep = List(24) {
            pickLine(lines, Situation.SLEEP, facts, recent, Random(it))!!.also { line -> recent = remember(recent, line) }
        }
        assertEquals(sleep.take(12), sleep.drop(12))
        assertEquals(RECENT_LINES, (1..100).fold(emptyList<Int>()) { r, i -> remember(r, lines[i]) }.size)
    }

    @Test
    fun favoriteStaysTheSameAndDiffersBetweenGhosts() {
        val pet = ghost()
        assertEquals(pet.favorite, pet.copy(name = "Other", hunger = 3f, wins = 4).favorite)
        assertEquals(Food.entries.toSet(), (0..100L).map { pet.copy(bornAt = it * 1000).favorite }.toSet())
        assertNotEquals(null, pet.copy(bornAt = -5).favorite)
        val meals = List(700) { pet.nextMeal(Random(it)) }
        assertEquals(Food.entries.toSet(), meals.toSet())
        assertEquals(pet.favorite, meals.groupingBy { it }.eachCount().maxBy { it.value }.key)
    }

    @Test
    fun answersStayWithinTheBar() {
        assertEquals(100f, ghost(98f).answered(5).happiness, 0f)
        assertEquals(0f, ghost(1f).answered(-2).happiness, 0f)
    }

    @Test
    fun mistakesInTheFileAreNamed() {
        for (bad in listOf("== hello\nHi\n== helo\nHi", "Hi", "== idle\nHi\n> Yes | 1 | Ok", "== ask\nHi?\n> Yes | x | Ok")) {
            val error = assertThrows(IllegalArgumentException::class.java) { parseLines(bad) }
            assertTrue(error.message!!, error.message!!.startsWith("lines.txt, line"))
        }
    }

    @Test
    fun oneDayIsNotDays() {
        assertEquals("1 day", ghost().blanks(DAY, fast = false)["days"])
        assertEquals("1 room", ghost().blanks(DAY, rooms = 1, fast = false)["rooms"])
        assertEquals("Mint candle, please", fill("{food}, please", mapOf("food" to "mint candle")))
    }
}
