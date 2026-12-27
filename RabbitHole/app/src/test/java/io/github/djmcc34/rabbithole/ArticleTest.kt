package io.github.djmcc34.rabbithole

import io.github.djmcc34.rabbithole.Answers.blocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ArticleTest {
    /** To read what the parser made of the answers: build/dump. Links are in <>. */
    @Test
    fun dump() {
        val out = File("build/dump").apply { mkdirs() }
        for (name in Answers.names) File(out, "$name.txt").writeText(blocks(name).joinToString("\n") { b ->
            var s = b.text
            for (span in b.spans.filter { it.kind == 'L' }.sortedByDescending { it.start }) s = s.substring(0, span.start) + "<" + s.substring(span.start, span.end) + ">" + s.substring(span.end)
            "${b.kind}${b.level} ${if (b.target.isEmpty()) "" else "{${b.target}} "}${s.replace("\n", " // ")}"
        })
    }

    @Test
    fun everyAnswerGivesCleanText() {
        assertTrue(Answers.names.map { it.substringBefore('_') }.toSet().size >= 28)
        for (name in Answers.names) {
            val blocks = blocks(name)
            assertTrue(name, blocks.isNotEmpty())
            for (b in blocks) {
                val where = "$name: ${b.kind} ${b.text.take(80)}"
                assertTrue(where, b.text.isNotBlank() || b.kind == 'I')
                assertFalse(where, Regex("</?(div|span|a|table|td|style|p)\\b|mw-parser|\\{\\{|&[a-z]+;|\\{\\\\|Cite error|\\u2060").containsMatchIn(b.text) && b.kind != 'C')
                for (s in b.spans) {
                    assertTrue(where, s.start in 0 until s.end && s.end <= b.text.length)
                    if (s.kind == 'L') assertTrue("$where -> ${s.target}", Regex("(w:|x:[a-z-]+:|#|e:https?://).+").matches(s.target))
                }
                if (b.kind == 'I') assertTrue("$where ${b.target}", Regex("https://[a-z]+\\.wikimedia\\.org/[^?]+").matches(b.target))
                if (b.kind == 'I' && "/thumb/" in b.target) assertTrue(b.target, Regex("[/-](20|40|60|120|250|330|500)px-").containsMatchIn(b.target))
            }
        }
    }

    private fun has(name: String, kind: Char, start: String) =
        assertTrue("$name: $kind $start", blocks(name).any { it.kind == kind && it.text.replace('\u00a0', ' ').startsWith(start) })

    @Test
    fun knownPlaces() {
        has("einstein_0", 'P', "Albert Einstein (14 March 1879 – 18 April 1955) was a German-born theoretical physicist")
        has("einstein_3", 'I', "")
        has("rabbit_0", 'P', "Rabbits are")
        has("quadratic_1", 'P', "x = (−b ± √(b² − 4ac))/2a.")
        has("water_0", 'P', "Molar mass: 18.015")
        has("mercury_0", 'L', "Mercury (planet), the closest planet to the Sun")
        has("wc2022_4", 'T', "Qatar\nRound 1: 11")
        has("wc2022_0", 'P', "Host country: Qatar")
        has("oscars_1", 'L', "Everything Everywhere All at Once")
        has("hanks_1", 'T', "1984\nTitle: Splash\nActor: Yes")
        has("elements_1", 'N', "[Table with 16 columns and 118 rows")
        has("arabic_0", 'P', "القاهرة")
        has("hebrew_2", 'P', "בתרגום השבעים")
        has("chinese_1", 'H', "历史")
        has("german_0", 'P', "Regierender Bürgermeister: Kai Wegner")
        has("year_1", 'L', "January 4")
    }

    @Test
    fun factsComeLast() {
        for (name in listOf("einstein_0", "water_0", "lion_0", "paris_0", "german_0", "stub_0", "arabic_0", "russian_0")) {
            val blocks = blocks(name)
            val at = blocks.indexOfFirst { it.kind == 'H' && it.text == "Facts" }
            assertTrue(name, at > 0 && blocks.take(at).any { it.kind == 'P' && it.text.length > 100 })
        }
    }

    @Test
    fun formulas() {
        fun written(mathMl: String) = mathText(parseHtml("<math>$mathMl</math>"))
        assertEquals("E = mc²", written("<mi>E</mi><mo>=</mo><mi>m</mi><msup><mi>c</mi><mrow><mn>2</mn></mrow></msup>"))
        assertEquals("(√(b − 4ac))/2a", written("<mfrac><msqrt><mi>b</mi><mo>−</mo><mn>4</mn><mi>a</mi><mi>c</mi></msqrt><mrow><mn>2</mn><mi>a</mi></mrow></mfrac>"))
        assertEquals("[formula]", written("<mtable><mtr><mtd><mi>a</mi></mtd></mtr></mtable>"))
    }

    @Test
    fun tables() {
        val small = parseArticle("<table><tr><th>Team</th><th>Pts</th></tr><tr><td><a href=\"/wiki/Ajax\">Ajax</a></td><td>7</td></tr></table>")
        assertEquals(listOf("R1 Team\tPts", "R0 Ajax\t7"), small.map { "${it.kind}${it.level} ${it.text}" })
        assertEquals("w:Ajax", small[1].spans.single().target)
        val spans = parseArticle("<table><tr><th rowspan=\"2\">Year of the film</th><th colspan=\"2\">Credited as</th></tr><tr><th>Actor</th><th>Role</th></tr>" +
            "<tr><td rowspan=\"2\">1999</td><td>Yes</td><td>A long name of a role</td></tr><tr><td>No</td><td></td></tr></table>")
        assertEquals(listOf("1999\nActor: Yes\nRole: A long name of a role", "1999\nActor: No"), spans.map { it.text })
    }

    @Test
    fun links() {
        assertEquals("w:C++ (language)#History", target("/wiki/C%2B%2B_(language)#History"))
        assertEquals("x:fr:Écluse", target("https://fr.wikipedia.org/wiki/%C3%89cluse"))
        assertEquals("e:https://example.org/a?b=c", target("//example.org/a?b=c"))
        assertEquals(null, target("/w/index.php?title=X&action=edit&redlink=1"))
        assertEquals(null, target("javascript:alert(1)"))
        assertEquals("https://upload.wikimedia.org/a/thumb/1/12/X.jpg/330px-X.jpg", pictureUrl("//upload.wikimedia.org/a/thumb/1/12/X.jpg/250px-X.jpg?x=1", 400))
        assertEquals("https://upload.wikimedia.org/a/thumb/1/12/X.tif/lossy-page1-500px-X.tif.jpg", pictureUrl("//upload.wikimedia.org/a/thumb/1/12/X.tif/lossy-page1-250px-X.tif.jpg", 4000))
        assertEquals(null, pictureUrl("https://example.org/x.png", 400))
    }

    @Test
    fun brokenPagesDoNoHarm() {
        val page = Answers.text("rabbit_0")
        val html = page.substring(page.indexOf("<div"))
        for (cut in 1 until 4000 step 37) parseArticle(html.take(cut * 4))
        parseArticle("<ul><li>a</p></ul></div><table><tr><td colspan=\"x\">b<td rowspan=\"-3\">c</table>&#xZZ;&;<")
        parseArticle("<div>".repeat(5000) + "x")
    }
}
