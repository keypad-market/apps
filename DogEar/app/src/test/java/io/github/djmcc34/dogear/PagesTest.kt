package io.github.djmcc34.dogear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PagesTest {
    private val w = 200
    private val h = 280

    /** A page of 600 by 840 points; [dark] says where the ink is in its small picture. */
    private fun page(paper: Int = 250, inkShade: Int = 60, dark: (Int, Int) -> Boolean) =
        sheet(600f, 840f, IntArray(w * h) { if (dark(it % w, it / w)) inkShade else paper }, w, h)

    private fun text(x: Int, y: Int) = x in 30..169 && y in 40..239 && y % 6 < 3
    private val whole = Box(0f, 0f, 600f, 840f)

    private fun assertCropped(s: Sheet) {
        assertEquals(90f, s.ink.left, 13f)
        assertEquals(510f, s.ink.right, 13f)
        assertEquals(120f, s.ink.top, 13f)
        assertEquals(717f, s.ink.bottom, 13f)
        assertTrue(s.ink.left < 90f && s.ink.right > 510f && s.ink.top < 120f) // no text is cut
    }

    @Test fun marginsAreCropped() = assertCropped(page { x, y -> text(x, y) })

    @Test fun grayPaperAndDust() = assertCropped(page(paper = 200) { x, y -> text(x, y) || x == 5 && y == 9 })

    @Test fun nightSlides() = assertCropped(page(paper = 20, inkShade = 240) { x, y -> text(x, y) })

    @Test fun darkScannerEdges() = assertCropped(page { x, y -> text(x, y) || x < 6 || y < 4 || x > 195 })

    @Test fun blankAndFullPagesStayWhole() {
        assertEquals(whole, page { _, _ -> false }.ink)
        assertEquals(whole, page { x, y -> (x / 9 + y / 9) % 2 == 0 }.ink)
        assertEquals(whole, page { _, _ -> true }.ink)
    }

    @Test fun textAtTheVeryEdgeIsKept() {
        val s = page { x, y -> y % 6 < 3 && x % 7 != 0 }
        assertEquals(whole, s.ink)
    }

    @Test fun aLonePageNumberIsNotBlownUp() {
        for (at in listOf(3, 98, 190)) {
            val ink = page { x, y -> x in at..at + 4 && y in 260..266 }.ink
            assertEquals(360f, ink.right - ink.left, 1f)
            assertTrue(ink.left >= 0 && ink.right <= 600.1f && ink.left <= at * 3 && ink.right >= (at + 5) * 3)
        }
    }

    private val sheet = Sheet(600f, 840f, Box(100f, 100f, 500f, 700f))

    @Test fun fitWidth() {
        val f = Frame(sheet, false, 240, 296, 1f)
        assertEquals(0.4f, f.scale, 0.001f)
        assertEquals(0f, f.left(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0f, f.left(300f), 0.01f)
        assertEquals(100f, f.top(Float.POSITIVE_INFINITY), 0.01f)
        assertEquals(0.6f, Frame(sheet, true, 240, 296, 1f).scale, 0.001f)
    }

    @Test fun shortPageStaysAtTheTop() {
        val f = Frame(Sheet(600f, 100f, Box(0f, 0f, 600f, 100f)), false, 240, 296, 1f)
        assertEquals(0f, f.top(Float.POSITIVE_INFINITY), 0f)
        assertEquals(Box(0f, 0f, 600f, 100f), f.tile(0f, 0f))
    }

    @Test fun everyPlaceIsCoveredByItsTileAndTilesStaySmall() {
        for (crop in listOf(true, false)) for (zoom in ZOOMS) {
            val f = Frame(sheet, crop, 240, 296, zoom)
            for (x in 0..600 step 50) for (y in 0..840 step 60) {
                val (left, top) = f.left(x.toFloat()) to f.top(y.toFloat())
                val t = f.tile(left, top)
                assertTrue(f.enough(t, left, top))
                assertTrue(t.left <= left && t.top <= top && t.left >= 0 && t.top >= 0)
                assertTrue(t.right >= minOf(600f, left + f.wide) - 0.01f && t.bottom >= minOf(840f, top + f.tall) - 0.01f)
                assertTrue(pixels(t.right - t.left, f.scale) <= 481 && pixels(t.bottom - t.top, f.scale) <= 593)
            }
        }
    }

    @Test fun movingFarNeedsANewTile() {
        val f = Frame(sheet, true, 240, 296, 4f)
        val t = f.tile(200f, 300f)
        assertTrue(f.enough(t, 200f, 300f + f.tall / 5))
        assertFalse(f.enough(t, 200f, 300f + f.tall / 2))
    }
}
