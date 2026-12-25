package io.github.djmcc34.risingtower

import android.graphics.Bitmap
import android.graphics.Color

private val PALETTE = mapOf(
    'K' to "#14101F", 'W' to "#FFFFFF", 'G' to "#6BC04B", 'g' to "#3E8A33", 'L' to "#D9F2B4", 'R' to "#E2483D",
    'Y' to "#FFC72C", 'S' to "#A9A4BC", 's' to "#6D6786", 'B' to "#B57A45", 'b' to "#7C4E28", 'C' to "#8FE0F2",
    'c' to "#3C9DB8",
).mapValues { Color.parseColor(it.value) }

/** One character per pixel; dots are see-through. */
private fun art(rows: String): Bitmap {
    val lines = rows.trimIndent().lines()
    val width = lines.maxOf { it.length }
    val pixels = IntArray(width * lines.size) { PALETTE[lines[it / width].getOrElse(it % width) { '.' }] ?: 0 }
    return Bitmap.createBitmap(pixels, width, lines.size, Bitmap.Config.ARGB_8888)
}

object Sprites {
    /** A frog with a red scarf, stretched while rising. */
    val rising = art("""
        ....KKK.KKK.
        ...KWWKKWWK.
        ...KWKKKWKK.
        ..KGGGGGGGGK
        ..KGGGGGGGGK
        ..KGKKKKKKGK
        ..KRRRRRRRRK
        .KRKGLLLLGK.
        KRK.KLLLLGK.
        .K..KGLLGGK.
        ...KGGKKGGK.
        ...KGK..KGK.
        ..KGGK.KGGK.
        ..KKK..KKK..
    """)
    val falling = art("""
        ....KKK.KKK.
        KK.KWWKKWWK.
        KRKKKWKKKWK.
        .KRGGGGGGGGK
        ..KRGGGGGGGK
        ..KGGKKKKGGK
        ..KRRRRRRRRK
        .KGGLLLLLGGK
        KGGKLLLLLKGK
        KGKKGLLLGKGK
        .KKGGKKKGGK.
        ...KKK.KKK..
    """)
    val slow = art("""
        KKKKKKKKK
        KCCCCCCCK
        .KWWWWWK.
        ..KWWWK..
        ...KWK...
        ..KCWCK..
        .KCCWCCK.
        KCWWWWWCK
        KKKKKKKKK
    """)
    val double = art("""
        ....K....
        ...KYK...
        ..KYYYK..
        .KYYYYYK.
        KKKYYYKKK
        ..KYYYK..
        KKKKKKKKK
        KYYYYYYYK
        KKKKKKKKK
    """)
}
