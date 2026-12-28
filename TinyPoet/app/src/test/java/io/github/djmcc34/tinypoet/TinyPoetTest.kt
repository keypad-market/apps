package io.github.djmcc34.tinypoet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

class TinyPoetTest {
    private val assets = File("src/main/assets")
    private val model by lazy { Model(File(assets, "poet.bin").readBytes()) }
    private val filter by lazy { Filter(File(assets, "blocklist.txt").readText()) }

    @Test
    fun kotlinGivesTheNumbersOfPyTorch() = VOICES.forEach { voice ->
        val model = Model(File(assets, voice.model).readBytes())
        val lines = javaClass.getResource("/parity-" + voice.model.removeSuffix(".bin") + ".txt")!!.readText().trimEnd().lines()
        val prompt = lines[0].replace("\\n", "\n")
        assertEquals(prompt.length, lines.size - 1)
        model.position = 0
        var worst = 0f
        for ((i, c) in prompt.withIndex()) {
            val logits = model.step(model.id(c))
            val expected = lines[i + 1].split(' ').map { it.toFloat() }
            for (j in expected.indices) worst = maxOf(worst, abs(logits[j] - expected[j]))
        }
        assertTrue("largest difference $worst", worst < 1e-3f)
    }

    @Test
    fun rewindingGivesTheSameNumbers() {
        model.position = 0
        val text = "#NIGHT\nThe stars"
        for (c in text) model.step(model.id(c))
        val first = model.logits.copyOf()
        model.position = 9
        for (c in text.substring(9)) model.step(model.id(c))
        assertTrue(first.indices.all { abs(first[it] - model.logits[it]) < 1e-5f })
    }

    @Test
    fun lowTemperaturePicksTheLikeliest() {
        val logits = floatArrayOf(1f, 3f, 2.9f, 0f)
        repeat(50) { assertEquals(1, sample(logits, 0.01f, Random(it))) }
    }

    @Test
    fun samplingFollowsTheWeights() {
        val logits = floatArrayOf(0f, kotlin.math.ln(3f), -100f)
        val random = Random(7)
        val counts = IntArray(3)
        repeat(20000) { counts[sample(logits, 1f, random)]++ }
        assertEquals(0.25, counts[0] / 20000.0, 0.02)
        assertEquals(0, counts[2])
    }

    @Test
    fun samplingKeepsToTheTopAndSkipsBanned() {
        val logits = FloatArray(30) { it.toFloat() / 10 }
        val random = Random(3)
        repeat(2000) {
            val i = sample(logits, 5f, random, banned = setOf(29, 28))
            assertTrue(i in 8..27) // the 20 likeliest that aren't banned
        }
        assertEquals(1, sample(floatArrayOf(0f, 1f), 1f, random, banned = setOf(0, 1))) // all banned: still an answer
    }

    @Test
    fun filterBlocksWholeWordsOnly() {
        val f = Filter("# a comment\nbadword\nbo*m\ntwo words\n")
        assertTrue(f.blocked("A Badword here"))
        assertTrue(f.blocked("booooom"))
        assertTrue(f.blocked("said two words."))
        assertFalse(f.blocked("badwords"))
        assertFalse(f.blocked("abadword"))
        assertFalse(f.blocked("two  words or bm"))
        assertEquals(4, f.endsBlocked("The badword "))
        assertEquals(-1, f.endsBlocked("The badword"))  // not ended yet: it may become another word
        assertEquals(-1, f.endsBlocked("The badwords "))
    }

    @Test
    fun realListBlocksAndAllowsWhatItShould() {
        assertTrue(File(assets, "blocklist.txt").readLines().size > 500)
        assertFalse(filter.blocked("Hell and heaven, damn the night! O lass, O class, O passing day, O Christ"))
        assertTrue(filter.blocked("the cock crows")) // allowed in what it learned from, never in what it writes
        assertFalse(filter.blocked("a girl on the hill, the big black crow, taste my wine"))
        assertTrue(filter.blocked("a slut on the hill"))
    }

    @Test
    fun aBlockedWordIsWrittenAgain() {
        val text = Poet(model, Filter("the\nand")).write("#THE SEA\n", 1f, Random(5))
        assertTrue(text.length > 80)
        assertFalse(Regex("(?<![a-z])(the|and)(?![a-z])").containsMatchIn(text.lowercase()))
    }

    @Test
    fun poemsEndAndStayInTheVocabulary() {
        val poet = Poet(model, filter)
        repeat(3) { seed ->
            val text = poet.write("#NIGHT\n", 0.8f, Random(seed))
            assertTrue(text.length in 1..LONGEST)
            assertTrue(text.all { it in model.chars })
            assertFalse(filter.blocked(text))
        }
        val title = poet.write("#", 0.8f, Random(1), oneLine = true)
        assertFalse(title.contains('\n'))
    }

    @Test
    fun stoppingStops() {
        var n = 0
        val text = Poet(model, filter).write("#LOVE\n", 0.8f, Random(2), stop = { ++n > 10 })
        assertTrue(text.length <= 10)
    }

    @Test
    fun savedPoemsComeBack() {
        val poems = listOf(Poem("The Sea", "Line one,\nline\ttwo \\ three\n\nStanza"), Poem("Night", "x"))
        assertEquals(poems, Shelf.decode(Shelf.encode(poems)))
        assertEquals(listOf(Poem("A", "b")), Shelf.decode("1\nA\tb\nbroken line"))
        assertEquals(emptyList<Poem>(), Shelf.decode(""))
    }

    @Test
    fun titles() {
        assertEquals("The Sea", titleCase("THE SEA"))
        assertEquals("Song of the Wind", titleCase("SONG OF THE WIND"))
    }

    @Test
    fun everyAssetIsReadable() {
        assertTrue(File(assets, "licenses.txt").readText().contains("CC BY 4.0"))
        for (v in VOICES) {
            val chars = Model(File(assets, v.model).readBytes()).chars
            assertTrue(v.themes.all { t -> t.all { it in chars } })
        }
    }
}
