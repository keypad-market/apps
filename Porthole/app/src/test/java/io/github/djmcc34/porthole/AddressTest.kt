package io.github.djmcc34.porthole

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressTest {
    @Test
    fun addressesAreAlwaysHttps() {
        assertEquals("https://example.com/a?b=1", Address.toUrl(" example.com/a?b=1 "))
        assertEquals("https://example.com", Address.toUrl("http://example.com"))
        assertEquals("https://example.com", Address.toUrl("HTTP://example.com"))
        assertEquals("https://example.com", Address.toUrl("https://example.com"))
        assertNull(Address.toUrl("  "))
    }

    @Test
    fun anythingElseIsASearch() {
        for (words in listOf("weather today", "weather", "what is 2.5 times 3", "intent:x", "file:///sdcard/a", "end.")) {
            assertTrue(words, Address.toUrl(words)!!.startsWith("https://www.google.com/search?q="))
        }
    }

    @Test
    fun aSiteIsItsHostWithoutWwwOrM() {
        assertEquals("example.com", Address.site("https://www.Example.com:443/x"))
        assertEquals("example.com", Address.site("https://m.example.com?q=1"))
        assertEquals("evil.net", Address.site("https://example.com@evil.net/"))
        assertEquals("m.io", Address.site("https://m.io/"))
        assertNull(Address.site("about:blank"))
    }

    @Test
    fun onlyTheSiteAndItsSubdomainsKeepCookies() {
        val sites = setOf("example.com")
        assertTrue(Address.keeps(".example.com", sites))
        assertTrue(Address.keeps("accounts.example.com", sites))
        assertFalse(Address.keeps("notexample.com", sites))
        assertFalse(Address.keeps("example.com.evil.net", sites))
        assertFalse(Address.keeps("example.com", emptySet()))
        val sub = setOf("en.example.com")
        assertTrue(Address.keeps(".example.com", sub))
        assertFalse(Address.keeps("example.com", sub)) // the parent's own, never sent to en.
        assertFalse(Address.keeps("de.example.com", sub))
    }

    @Test
    fun aBareNameOffersComAndOrg() {
        val offers = Address.suggestions("Wikipedia").map { it.second }
        assertTrue(offers.containsAll(listOf("https://wikipedia.com", "https://wikipedia.org")))
        assertTrue(Address.suggestions("example.net").first().second == "https://example.net")
        val words = Address.suggestions("two words").map { it.second }
        assertTrue(words.size == 3 && words[0].startsWith("https://www.google.com/search?q="))
        assertTrue(words[1] == "https://www.google.com/search?tbm=isch&q=two+words")
        assertTrue(words[2] == "https://www.google.com/search?tbm=vid&q=two+words")
        assertTrue(Address.suggestions("  ").isEmpty())
    }

    @Test
    fun onlyWebLinksAreTakenFromOtherApps() {
        assertEquals("https://www.instagram.com/p/abc/", Address.fromLink("http://www.instagram.com/p/abc/"))
        assertEquals("https://example.com", Address.fromLink("https://example.com"))
        assertNull(Address.fromLink("javascript:alert(1)"))
        assertNull(Address.fromLink("file:///sdcard/a.html"))
        assertNull(Address.fromLink("example.com"))
        assertNull(Address.fromLink(null))
    }
}
