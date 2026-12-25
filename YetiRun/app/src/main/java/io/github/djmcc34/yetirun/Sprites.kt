package io.github.djmcc34.yetirun

import android.graphics.Bitmap
import android.graphics.Color

private val PALETTE = mapOf(
    'K' to "#1B2230", 'W' to "#FFFFFF", 'S' to "#C3D3E8", 'L' to "#A9B4C4", 'D' to "#6B7688",
    'G' to "#1F7A4D", 'g' to "#3BA86D", 'B' to "#7A4A2A", 'R' to "#D7263D", 'Y' to "#FFC72C",
    'U' to "#2457C5", 'P' to "#F2B98A", 'C' to "#8FCDF2",
).mapValues { Color.parseColor(it.value) }

/** One character per pixel; dots are see-through. */
private fun art(rows: String): Bitmap {
    val lines = rows.trimIndent().lines()
    val width = lines.maxOf { it.length }
    val pixels = IntArray(width * lines.size) { PALETTE[lines[it / width].getOrElse(it % width) { '.' }] ?: 0 }
    return Bitmap.createBitmap(pixels, width, lines.size, Bitmap.Config.ARGB_8888)
}

object Sprites {
    val tree = art("""
        ......K......
        .....KGK.....
        .....KgK.....
        ....KWGgK....
        ....KGGgK....
        ...KWGGggK...
        ..KKKGGgKKK..
        ...KGGGggK...
        ..KWWGGGggK..
        .KGGGGGGgggK.
        .KKKGGGGgKKK.
        ..KGGGGGgggK.
        .KWWWGGGGgggK
        KGGGGGGGGgggK
        KKKKKKKKKKKKK
        .....KBK.....
        .....KKK.....
    """)
    val rock = art("""
        ....KKKKK...
        ..KKWWLLDK..
        .KWWLLLDDDK.
        .KWLLLDDDDK.
        KLLLLDDDDDDK
        KLLDDDDDDDDK
        .KKKKKKKKKK.
    """)
    val mogul = art("""
        ....DDDDDD....
        ..DDWWWWWWDD..
        .DWWWWWWWSSSD.
        DWWWWWSSSSSLLD
        .LLLLLLLLLLLL.
    """)
    val ramp = art("""
        .KKKKKKKKKKKKKK.
        .KCCCCCCCCCCCCK.
        .KCCUUCCCCUUCCK.
        KCCCCUUCCUUCCCCK
        KCCCCCUUUUCCCCCK
        KCCCCCCUUCCCCCCK
        KWWWWWWWWWWWWWWK
        KKKKKKKKKKKKKKKK
    """)
    val redFlag = art("""
        KKKKKKK.
        KRRRRRRK
        KRRRRRRK
        KRRRRRRK
        KKKKKKK.
        KK......
        KK......
        KK......
        KK......
        KK......
    """)
    val blueFlag = art("""
        .KKKKKKK
        KUUWWUUK
        KUUWWUUK
        KUUWWUUK
        .KKKKKKK
        ......KK
        ......KK
        ......KK
        ......KK
        ......KK
    """)
    val front = art("""
        ...KRRK...
        ..KRRRRK..
        ..KKKKKK..
        ..KPPPPK..
        .KYYYYYYK.
        KYKYYYYKYK
        KPKYYYYKPK
        ..KYYYYK..
        ..KUUUUK..
        ..KUKKUK..
        ..KKKKKK..
    """)
    val side = art("""
        ...KRRRK..
        ..KRRRRRK.
        ..KRPKKKK.
        ..KPPPPPK.
        ...KYYYK..
        ..KYYYYYK.
        ..KYYKYPK.
        ..KYYKKK..
        ..KUUUUK..
        ..KUUKUUK.
        ..KKKKKKK.
    """)
    val tuck = art("""
        ...KRRK...
        ..KRRRRK..
        ..KKKKKK..
        .KYPPPPYK.
        KYYYYYYYYK
        KPKUUUUKPK
        ..KUKKUK..
        ..KKKKKK..
    """)
    val yeti = art("""
        ....KKKKKKKK....
        ...KWWWWWWWWK...
        ..KWWWWWWWWWWK..
        ..KWCCCCCCCCWK..
        ..KWCKKCCKKCWK..
        ..KWCWKCCKWCWK..
        ..KWCCCCCCCCWK..
        ..KWCKKKKKKCWK..
        ..KWCKWKKWKCWK..
        .KWWWCCCCCCWWWK.
        KWWWWWWWWWWWWWWK
        KWWSWWWWWWWWSWWK
        KWWKWWSWWSWWKWWK
        KWWKWWWWWWWWKWWK
        KCCKWWWSSWWWKCCK
        .KKKWWWWWWWWKKK.
        ...KWWWKKWWWK...
        ..KWWWK..KWWWK..
        ..KCCCK..KCCCK..
        ..KKKKK..KKKKK..
    """)
    val yetiArmsUp = art("""
        .KK.KKKKKKKK.KK.
        KCCKWWWWWWWWKCCK
        KWWKWWWWWWWWKWWK
        KWWKCCCCCCCCKWWK
        KWWKCKKCCKKCKWWK
        KWWKCWKCCKWCKWWK
        KWWKCCCCCCCCKWWK
        KWWKCKKKKKKCKWWK
        KWWWCCKKKKCCWWWK
        .KWWWCCCCCCWWWK.
        ..KWWWWWWWWWWK..
        ...KWWWWWWWWK...
        ...KWWSWWSWWK...
        ...KWWWWWWWWK...
        ...KWWWSSWWWK...
        ...KWWWWWWWWK...
        ...KWWWKKWWWK...
        ...KWWWKKWWWK...
        ...KCCCKKCCCK...
        ...KKKKKKKKKK...
    """)
}
