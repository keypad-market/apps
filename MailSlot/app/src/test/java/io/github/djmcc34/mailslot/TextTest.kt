package io.github.djmcc34.mailslot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class TextTest {
    @Test
    fun linksInPlainTextLoseTheirPunctuation() {
        assertEquals(
            listOf(Words("See"), Link("", "https://a.example/x"), Words("or"), Link("", "http://b.example/w_(y)")),
            plainToBlocks("See https://a.example/x, or <http://b.example/w_(y)>."),
        )
    }

    @Test
    fun wrappedLinesAreJoinedAndShortOnesAreNot() {
        val long = "x".repeat(70)
        assertEquals(listOf(Words("$long next\nshort\nline")), plainToBlocks("$long\r\nnext\r\nshort\r\nline"))
        assertEquals(listOf(Words("$long\n> quote")), plainToBlocks("$long\n> quote"))
    }

    @Test
    fun brokenHtmlStillGivesText() {
        assertEquals(listOf(Words("a < b & c &nosuch; d")), htmlToBlocks("a < b & c &nosuch; d"))
        assertEquals(listOf(Words("one\ntwo")), htmlToBlocks("<div>one<div title='>'>two"))
        assertEquals(listOf(Words("x")), htmlToBlocks("x<!-- never closed"))
        assertEquals(listOf(Words("shown")), htmlToBlocks("<style>shown"))
        assertEquals(listOf(Words("text <a href=\"https://x.example")), htmlToBlocks("text <a href=\"https://x.example"))
        assertEquals(emptyList<Block>(), htmlToBlocks(""))
    }

    @Test
    fun hiddenPartsAreSkippedWithWhatIsInThem() {
        assertEquals(listOf(Words("after")), htmlToBlocks("<div style='DISPLAY : none'>a<div>b</div>c</div>after"))
    }

    @Test
    fun sameLinkTwiceIsShownOnce() {
        val url = "https://shop.example/1"
        assertEquals(listOf(Link("Shoes", url)), htmlToBlocks("<a href=$url><img src=x></a><a href=$url>Shoes</a><a href=$url>Shoes</a>"))
    }

    @Test(timeout = 5000)
    fun hostileMessagesDontHang() {
        for (piece in listOf("<", "<a", "<a href=\"", "<!--", "<div style=display:none>", "<b><i style='display:none'>", "&#", "&amp", "<script>", "\u200C ", "<a href=https://x.example>")) {
            htmlToBlocks(piece.repeat(500_000 / piece.length))
            plainToBlocks(piece.repeat(500_000 / piece.length))
        }
    }

    @Test
    fun tooLongIsCut() {
        assertEquals(Cut, plainToBlocks("word ".repeat(100_000)).last())
        assertEquals(Cut, htmlToBlocks("<p>word</p>".repeat(100_000)).last())
        assertTrue(htmlToBlocks("<p>word</p>".repeat(100)).last() is Words)
    }

    @Test
    fun goesToSeesThroughTricks() {
        assertEquals("evil.example", goesTo("https://www.bank.example@evil.example/login"))
        assertEquals("evil.example", goesTo("https://evil.example\\@www.bank.example/"))
        assertEquals("evil.example:8443", goesTo("HTTPS://Evil.Example:8443?x=@bank.example"))
        assertTrue(goesTo("https://bаnk.example/").startsWith("xn--")) // the "а" is Cyrillic
        assertEquals("rosa@mail.example", goesTo("mailto:rosa@mail.example?subject=x"))
    }

    @Test
    fun linesAreCleaned() {
        assertEquals("a b exe.txt", oneLine(" a\r\n b\u202E\u0000 exe.txt\u200B"))
        assertEquals("👨‍👩‍👧", oneLine("👨‍👩‍👧"))
        assertEquals("é", repair("Ã©"))
        assertEquals("é", repair("é"))
    }

    @Test
    fun alphabets() {
        assertEquals("é", decodeText("é".toByteArray(), null, false))
        assertEquals("é", decodeText(byteArrayOf(0xE9.toByte()), "us-ascii", false))
        assertEquals("“", decodeText(byteArrayOf(0x93.toByte()), "iso-8859-1", false))
        assertTrue(decodeText("<meta charset='koi8-r'>Привет".toByteArray(charset("koi8-r")), null, true).endsWith("Привет"))
    }

    @Test
    fun dates() {
        val now = ZonedDateTime.of(2026, 12, 25, 10, 0, 0, 0, ZoneOffset.UTC)
        fun short(t: ZonedDateTime) = shortDate(t.toInstant().toEpochMilli(), now.toInstant().toEpochMilli(), false, ZoneOffset.UTC)
        assertEquals("9:41 AM", short(now.withHour(9).withMinute(41)))
        assertEquals("Thu", short(now.minusDays(1)))
        assertEquals("Dec 18", short(now.minusDays(7)))
        assertEquals("12/25/25", short(now.minusYears(1)))
        assertEquals("", shortDate(0, 1, true))
        assertEquals("84 KB", sizeText(84 * 1024))
        assertEquals("1.5 MB", sizeText(1536 * 1024))
    }
}
