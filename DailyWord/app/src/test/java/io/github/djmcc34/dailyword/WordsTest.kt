package io.github.djmcc34.dailyword

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    private val answers = File("src/main/res/raw/answers.txt").readLines()
    private val allowed = File("src/main/res/raw/allowed.txt").readLines()

    /** H hit, P present, - miss. */
    private fun marks(guess: String, answer: String) =
        score(guess, answer).joinToString("") { mapOf(Mark.HIT to "H", Mark.PRESENT to "P", Mark.MISS to "-")[it]!! }

    @Test
    fun scoresSimpleGuesses() {
        assertEquals("HHHHH", marks("crane", "crane"))
        assertEquals("-----", marks("moist", "ankle"))
        assertEquals("P---H", marks("abide", "crane"))
    }

    @Test
    fun scoresRepeatedLetters() {
        assertEquals("P----", marks("allay", "banjo")) // one A in the answer, so only the first A counts
        assertEquals("P-H-H", marks("eerie", "three")) // the exact E is used before the misplaced one
        assertEquals("P-P--", marks("speed", "abuse"))
        assertEquals("HH---", marks("mamma", "maize"))
        assertEquals("PP-PH", marks("added", "dread"))
    }

    @Test
    fun tapsCycleThenLock() {
        val t = Typing()
        t.tap(2, 0)
        t.tap(2, 100)
        assertEquals("b", t.text)
        assertEquals("abc", t.cycling(200))
        t.tap(2, 200)
        t.tap(2, 300)
        assertEquals("a", t.text) // wraps
        t.tap(2, 300 + Typing.LOCK_MS)
        assertEquals("aa", t.text) // too late to cycle, so it is a new letter
        t.lock()
        t.tap(2, 1400)
        assertEquals("aaa", t.text)
        t.tap(9, 1450)
        repeat(3) { t.tap(9, 1500) }
        assertEquals("aaaz", t.text)
    }

    @Test
    fun fifthLetterStillCyclesButSixthIsIgnored() {
        val t = Typing("crab")
        t.tap(7, 0)
        t.tap(7, 10)
        assertEquals("crabq", t.text)
        t.tap(3, 20)
        assertEquals("crabq", t.text)
        t.tap(7, 30)
        assertEquals("crabq", t.text) // locked by the other key
        t.delete()
        assertEquals("crab", t.text)
        assertNull(t.cycling(40))
    }

    @Test
    fun dailyWordDependsOnlyOnTheDate() {
        val day = LocalDate.of(2026, 12, 24).toEpochDay()
        assertEquals("label", dailyAnswer(answers, day))
        assertEquals(answers.size, (0 until answers.size).map { dailyAnswer(answers, day + it) }.toSet().size)
        assertEquals(dailyAnswer(answers, day), dailyAnswer(answers, day + answers.size))
        dailyAnswer(answers, -5) // a clock set before 1970 must not crash
    }

    @Test
    fun listsAreClean() {
        assertTrue((answers + allowed).all { it.matches(Regex("[a-z]{5}")) })
        assertEquals(answers.size, answers.toSet().size)
        assertTrue(allowed.containsAll(answers))
    }

    private fun played(day: Long, won: Boolean) =
        Round("crane", day, MutableList(if (won) 3 else TRIES) { "moist" }.also { if (won) it[2] = "crane" })

    @Test
    fun streakNeedsConsecutiveWins() {
        val stats = Stats()
        stats.record(played(10, true))
        stats.record(played(11, true))
        stats.record(played(11, true)) // same day again
        assertEquals(2, stats.streak(11))
        assertEquals(2, stats.streak(12)) // today not played yet
        assertEquals(0, stats.streak(13))
        stats.record(played(13, true))
        assertEquals(1, stats.streak(13))
        stats.record(played(14, false))
        assertEquals(0, stats.streak(14))
        assertEquals(2, stats.bestStreak)
        assertEquals(3, stats.wins[2])
        assertEquals(1, stats.losses)
        assertEquals(stats.save(), Stats.load(stats.save())!!.save())
    }

    @Test
    fun roundSurvivesSaving() {
        val round = Round("crane", 5)
        round.typing.tap(2, 0)
        assertEquals("a", Round.load(round.save())!!.typing.text)
        round.typing = Typing("moist")
        round.enter()
        round.typing = Typing("crane")
        round.enter()
        val loaded = Round.load(round.save())!!
        assertTrue(loaded.won && loaded.over)
        assertEquals(Mark.HIT, loaded.letters()['c'])
        assertEquals(Mark.MISS, loaded.letters()['m'])
        assertFalse(Round("crane", 5).over)
        assertNull(Round.load("junk"))
    }
}
