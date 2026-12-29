package io.github.djmcc34.porthole

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdsTest {
    @Test
    fun blocksListedNamesAndWhatIsUnderThem() {
        val ads = Ads.parse(sequenceOf("# comment", "127.0.0.1 localhost", "127.0.0.1 ads.example.com"))
        assertTrue(Ads.blocked("ADS.example.com", ads))
        assertTrue(Ads.blocked("a.ads.example.com", ads))
        assertFalse(Ads.blocked("example.com", ads))
        assertFalse(Ads.blocked("badads.example.com", ads))
        assertFalse(Ads.blocked("localhost", ads))
    }
}
