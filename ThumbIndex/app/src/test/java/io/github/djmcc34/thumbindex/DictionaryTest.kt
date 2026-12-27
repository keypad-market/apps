package io.github.djmcc34.thumbindex

import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With the real dictionary. */
class DictionaryTest {
    private val dictionary = RandomAccessFile("src/main/assets/dictionary.bin", "r").channel.use {
        Dictionary(it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()))
    }

    private fun suggested(text: String) = dictionary.suggest(text).map { it.entry.word }
    private fun corrected(text: String) = dictionary.correct(fold(text)).map { it.word }

    @Test
    fun foldsLikeTheScript() {
        assertEquals("creme brulee", fold("Crème brûlée"))
        assertEquals("dont", fold(" Don't "))
        assertEquals("us", fold("U.S."))
        assertEquals("well known", fold("well-known"))
        assertEquals("", fold("?!"))
    }

    @Test
    fun everyWordIsSortedAndFound() {
        var last = ""
        for (i in 0 until dictionary.size step 97) {
            val entry = dictionary.entry(i)
            val key = fold(entry.word)
            assertTrue("$last $key", last <= key)
            last = key
            assertTrue(entry.word, entry in dictionary.find(entry.word))
            assertEquals(entry.word, entry, dictionary.find(entry.word).first())
        }
        assertEquals(emptyList<Entry>(), dictionary.find("zzzzz"))
        assertEquals(emptyList<Entry>(), dictionary.find("aaaaaaaaaaaaab"))
    }

    @Test
    fun everyArticleCanBeRead() {
        for (i in 0 until dictionary.size step 211) {
            val article = dictionary.article(i)
            assertTrue(dictionary.entry(i).word, article.bases.isNotEmpty() || article.parts.isNotEmpty())
            for (base in article.bases) assertTrue(base, dictionary.find(base).isNotEmpty())
            assertTrue(article.parts.all { p -> p.name.isNotEmpty() && p.senses.isNotEmpty() && p.senses.all { it.definition.isNotEmpty() } })
        }
        dictionary.article(0)
        dictionary.article(dictionary.size - 1)
    }

    @Test
    fun suggestsCommonWordsFirst() {
        assertEquals("the", suggested("th").first { it.length > 2 })
        assertEquals("house", suggested("house").first())
        assertTrue("household" in suggested("house"))
        assertEquals("elephant", suggested("eleph").first())
        assertTrue("ice cream" in suggested("ice cr"))
        assertEquals("don't", suggested("dont").first())
        assertEquals(emptyList<String>(), suggested(" "))
        assertTrue(suggested("s").size == 40)
    }

    @Test
    fun rudeWordsAreNotSuggestedUntilTheyAreTyped() {
        assertFalse("fuck" in suggested("fu"))
        assertEquals("fuck", suggested("fuck").first())
    }

    @Test
    fun correctsMistakes() {
        for ((typed, meant) in mapOf(
            "recieve" to "receive", "definately" to "definitely", "seperate" to "separate", "occured" to "occur", "tommorow" to "tomorrow",
            "wierd" to "weird", "beleive" to "believe", "adress" to "address", "neccessary" to "necessary", "freind" to "friend",
            "goverment" to "government", "embarass" to "embarrass", "hte" to "the", "langauge" to "language", "elefant" to "elephant",
            "rythm" to "rhythm", "calender" to "calendar", "gaurd" to "guard", "untill" to "until",
        )) assertTrue("$typed: ${corrected(typed)}", meant in corrected(typed).take(4) || dictionary.find(typed).isNotEmpty())
        assertEquals("receive", suggested("recieve").first())
    }

    /** The quick way must give what the plain way gives. */
    @Test
    fun correctionsAreComplete() {
        fun distance(a: String, b: String): Int {
            val t = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
            for (i in 1..a.length) for (j in 1..b.length) {
                t[i][j] = minOf(t[i - 1][j] + 1, t[i][j - 1] + 1, t[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) t[i][j] = minOf(t[i][j], t[i - 2][j - 2] + 1)
            }
            return t[a.length][b.length]
        }
        val all = (0 until dictionary.size step 64).flatMap { block ->
            (block until minOf(block + 64, dictionary.size)).filter { it % 7 == 0 }
        }.map { dictionary.entry(it) }.filter { it.rank > 0 }.map { fold(it.word) to it }
        for (typed in listOf("hte", "lnagauge", "elefant", "xylofone", "brid")) {
            val allowed = if (typed.length <= 4) 1 else 2
            val expected = all.filter { distance(it.first, typed) <= allowed }.map { it.second }.toSet()
            val found = dictionary.correct(typed, 5000).filter { it.number % 7 == 0 }.toSet()
            assertEquals(typed, expected, found)
        }
    }

    @Test
    fun findsBaseForms() {
        for ((form, base) in mapOf(
            "ran" to "run", "mice" to "mouse", "went" to "go", "better" to "good", "women" to "woman", "children" to "child",
        )) assertTrue(form, dictionary.find(form).any { base in dictionary.article(it.number).bases })
        for ((form, base) in mapOf(
            "dogs" to "dog", "houses" to "house", "stopped" to "stop", "hoping" to "hope", "carries" to "carry", "happiest" to "happy",
            "watches" to "watch", "tried" to "try", "bigger" to "big", "looked" to "look", "knives" to "knife", "danced" to "dance",
        )) assertTrue("$form: ${dictionary.lookUp(form)}", base in dictionary.lookUp(form).map { it.word } || dictionary.article(dictionary.find(form).first().number).bases == listOf(base))
        assertEquals("elephant", suggested("elephants").first())
        assertEquals("elephant", dictionary.lookUp("elephants").first().word)
        assertEquals("China", dictionary.lookUp("China").first().word)
    }

    @Test
    fun everydayWordsHaveAnArticle() {
        val words = ("the with they and of to in is you that it he was for on are as his at be this have from or one had by but not what all " +
            "were we when your can said there use an each which she do how their if will up other about out many then them these so some her would " +
            "make like him into time has look two more write go see number no way could people my than first water been call who oil its now find " +
            "long down day did get come made may part again because very").split(" ")
        assertEquals(100, words.distinct().size)
        for (word in words) {
            val entry = dictionary.lookUp(word).firstOrNull()
            assertTrue(word, entry != null && dictionary.article(entry.number).run { parts.isNotEmpty() || bases.isNotEmpty() })
        }
    }

    @Test
    fun wordsOfTheDay() {
        val year = (0L until dictionary.dailyWords).map { dictionary.daily(it).word }
        assertEquals(year.size, year.toSet().size)
        assertTrue(year.size > 1000)
        assertEquals(dictionary.daily(3), dictionary.daily(3L + dictionary.dailyWords))
        dictionary.daily(-1)
    }

    @Test
    fun parsesArticles() {
        val a = parseArticle("Frun\nPnoun\nDa score\nEone\nEtwo\nSx y|z\nDother\nPverb\nDmove\nAwalk\nNtrot|hurry")
        assertEquals(listOf("run"), a.bases)
        assertEquals(listOf("noun", "verb"), a.parts.map { it.name })
        assertEquals(listOf("x y", "z"), a.parts[0].senses[0].synonyms)
        assertEquals(listOf("one", "two"), a.parts[0].senses[0].examples)
        assertEquals(emptyList<String>(), a.parts[0].senses[1].examples)
        assertEquals(listOf("trot", "hurry"), a.parts[1].senses[0].similar)
        assertEquals(listOf("walk"), a.parts[1].senses[0].antonyms)
    }
}
