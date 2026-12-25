package io.github.djmcc34.stackkiln

import android.graphics.Bitmap
import android.graphics.Color

private val PALETTE = mapOf(
    'K' to "#1B1410", 'W' to "#FFF6E0", 'R' to "#D8452E", 'r' to "#9C2A1C", 'B' to "#2F6FD0", 'b' to "#1B4488",
    'G' to "#4FA84A", 'g' to "#2C6B2C", 'Y' to "#F2B632", 'y' to "#A87412", 'D' to "#4A4038", 'O' to "#FF8A1E",
).mapValues { Color.parseColor(it.value) }

/** One character per pixel; dots are see-through. */
private fun art(rows: String): Bitmap {
    val lines = rows.trimIndent().lines()
    val width = lines.maxOf { it.length }
    val pixels = IntArray(width * lines.size) { PALETTE[lines[it / width].getOrElse(it % width) { '.' }] ?: 0 }
    return Bitmap.createBitmap(pixels, width, lines.size, Bitmap.Config.ARGB_8888)
}

const val TILE_PIXELS = 12

/** Each glaze has its own pattern, so they can be told apart without color. */
object Sprites {
    val blocks = arrayOf(
        // Brick red with a big dot.
        art("""
            .KKKKKKKKKK.
            KRRRRRRRRRrK
            KRRRRRRRRRrK
            KRRRWWWWRRrK
            KRRWWWWWWRrK
            KRRWWWWWWRrK
            KRRWWWWWWRrK
            KRRWWWWWWRrK
            KRRRWWWWRRrK
            KRRRRRRRRRrK
            KrrrrrrrrrrK
            .KKKKKKKKKK.
        """),
        // Blue with level stripes.
        art("""
            .KKKKKKKKKK.
            KBBBBBBBBBbK
            KBBBBBBBBBbK
            KWWWWWWWWWWK
            KWWWWWWWWWWK
            KBBBBBBBBBbK
            KBBBBBBBBBbK
            KWWWWWWWWWWK
            KWWWWWWWWWWK
            KBBBBBBBBBbK
            KbbbbbbbbbbK
            .KKKKKKKKKK.
        """),
        // Green with a cross.
        art("""
            .KKKKKKKKKK.
            KWGGGGGGGGWK
            KWWGGGGGGWWK
            KGWWGGGGWWgK
            KGGWWGGWWGgK
            KGGGWWWWGGgK
            KGGGWWWWGGgK
            KGGWWGGWWGgK
            KGWWGGGGWWgK
            KWWGGGGGGWWK
            KWggggggggWK
            .KKKKKKKKKK.
        """),
        // Yellow with a dark square ring.
        art("""
            .KKKKKKKKKK.
            KYYYYYYYYYyK
            KYYYYYYYYYyK
            KYYKKKKKKYyK
            KYYKYYYYKYyK
            KYYKYYYYKYyK
            KYYKYYYYKYyK
            KYYKYYYYKYyK
            KYYKKKKKKYyK
            KYYYYYYYYYyK
            KyyyyyyyyyyK
            .KKKKKKKKKK.
        """),
        // The kiln: a dark oven with a flame.
        art("""
            .WWWWWWWWWW.
            WKKKKKKKKKKW
            WKDDDOODDDKW
            WKDDOODDDDKW
            WKDDOOODDDKW
            WKDOOOOODDKW
            WKDOOWOOODKW
            WKDOWWWOODKW
            WKDOWWWOODKW
            WKDDOWOODDKW
            WKKKKKKKKKKW
            .WWWWWWWWWW.
        """),
    )
}
