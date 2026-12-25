package io.github.djmcc34.ghosty

import android.graphics.Canvas
import android.graphics.Paint

// Pixel art as text: each letter is one pixel, and '.' is empty.
// 'W' (body) and 'S' (shadow) are missing here: they come from the ghost's GhostColor.
val PALETTE = mapOf(
    'K' to 0xFF201C38.toInt(),    // eyes and mouth
    'P' to 0xFFFFAABE.toInt(), // cheeks
    'B' to 0xFF5AA0FF.toInt(),  // tear
    'O' to 0xFFFF8C28.toInt(),  // flame edge
    'Y' to 0xFFFFE66E.toInt(), // flame centre
    'C' to 0xFFE6D7BE.toInt(), // candle wax
    'R' to 0xFFFF5078.toInt(), // bow, ball
    'D' to 0xFFB42850.toInt(), // bow knot
    'N' to 0xFF4678E6.toInt(), // cap
    'M' to 0xFF2D4BA0.toInt(), // cap brim
    'E' to 0xFFF5EBD7.toInt(), // eggshell
    'F' to 0xFFC8B9A0.toInt(), // eggshell shadow
    'V' to 0xFF7A54C0.toInt(), // witch hat, bat
    'X' to 0xFF28A0A0.toInt(), // scarf
    'L' to 0xFF5AC86E.toInt(), // slime
    'Q' to 0xFF3C9650.toInt(), // slime shadow
    'I' to 0xFFF5F0E1.toInt(), // bone, ghost's die
    'J' to 0xFFE05050.toInt(), // enemy's die
    'H' to 0xFFD04860.toInt(), // horns
    'Z' to 0xFFB4B4DC.toInt(), // sleeping z
    'T' to 0xFF8C8CA0.toInt(), // tombstone
    'U' to 0xFF5F5F78.toInt(), // tombstone shadow and lettering
    'G' to 0xFF9682D2.toInt(), // egg spots
)

const val SPRITE_WIDTH = 16

private fun blankRows(count: Int) = List(count) { ".".repeat(SPRITE_WIDTH) }

/** Everything that differs by age. Ghosts and eggs are 16 wide and 20 tall. */
private class StageArt(
    val body: List<String>,
    val bow: List<String>, val bowX: Int, val bowY: Int,
    val cap: List<String>, val capY: Int,
    val eyeX: Int, val faceY: Int,
)

private val BIG_BOW = listOf(
    "RR...RR",
    "RRRDRRR",
    "RRRDRRR",
    "RR...RR",
)

private val BABY = StageArt(
    body = blankRows(10) + listOf(
        "......WWWW......",
        "....WWWWWWWS....",
        "...WWWWWWWWWS...",
        "...WWWWWWWWWS...",
        "...WWWWWWWWWS...",
        "...WWWWWWWWWS...",
        "...WWWWWWWWWS...",
        "...WWWWWWWWWS...",
        "...WWWWWWWWSS...",
        "...WW.WWWW.SS...",
    ),
    bow = listOf(
        "RR.RR",
        "RRDRR",
        "RR.RR",
    ),
    bowX = 8, bowY = 8,
    cap = listOf(
        "......NNNN......",
        "....NNNNNNNN....",
        "....MMMMMMMMMM..",
    ),
    capY = 9,
    eyeX = 4, faceY = 13,
)

private val KID = StageArt(
    body = blankRows(5) + listOf(
        "......WWWW......",
        "....WWWWWWWS....",
        "...WWWWWWWWWS...",
    ) + List(10) { "..WWWWWWWWWWWS.." } + listOf(
        "..WWW.WWWW.WSS..",
        "..WW...WW...SS..",
    ),
    bow = BIG_BOW, bowX = 7, bowY = 3,
    cap = listOf(
        ".....NNNNNN.....",
        "....NNNNNNNN....",
        "...NNNNNNNNNN...",
        "...MMMMMMMMMMMM.",
    ),
    capY = 4,
    eyeX = 3, faceY = 10,
)

private val ADULT = StageArt(
    body = blankRows(4) + listOf(
        ".....WWWWWW.....",
        "...WWWWWWWWWS...",
        "..WWWWWWWWWWWS..",
    ) + List(10) { ".WWWWWWWWWWWWWS." } + listOf(
        ".WWWWWWWWWWWWSS.",
        ".WWWW.WWWW.WWSS.",
        "..WW...WW...SS..",
    ),
    bow = BIG_BOW, bowX = 7, bowY = 2,
    cap = listOf(
        ".....NNNNNN.....",
        "...NNNNNNNNNN...",
        "..NNNNNNNNNNNN..",
        "..MMMMMMMMMMMMMM",
    ),
    capY = 3,
    eyeX = 3, faceY = 9,
)

private val CROWN = listOf(
    "Y..YY..Y",
    "YYYYYYYY",
    "YRYYYYRY",
)

private val WITCH_HAT = listOf(
    ".......VV.......",
    "......VVV.......",
    ".....VVVVVV.....",
    "....OOOOOOOO....",
    ".VVVVVVVVVVVVVV.",
)

private val HALO = listOf("....YYYYYYYY....")

// Left horn, eyes and cheek. stampPair() adds the mirrored right one.
private val HORN = listOf(
    "H..",
    "HH.",
    ".HH",
)
private val HAPPY_EYE = listOf(
    ".K.",
    "K.K",
)
private val OPEN_EYE = listOf(
    "KK",
    "KK",
)
private val SAD_EYE = listOf(
    "..K",
    "KK.",
    "KK.",
)
private val CLOSED_EYE = listOf(
    "...",
    "KKK",
)
private val CHEEK = listOf("PP")

private val HAPPY_MOUTH = listOf(
    "K..K",
    ".KK.",
)
private val OKAY_MOUTH = listOf("KKKK")
private val SAD_MOUTH = listOf(
    ".KK.",
    "K..K",
)
private val SLEEPING_MOUTH = listOf("KK")

/** Builds a ghost by stamping its clothes and face onto a plain body. */
fun ghostSprite(
    pet: Pet, stage: Stage, lookX: Int = 0, eyesClosed: Boolean = false, asleep: Boolean = false,
): List<String> {
    val art = when (stage) {
        Stage.BABY -> BABY
        Stage.KID -> KID
        Stage.ADULT -> ADULT
    }
    // Hats from the dungeon replace the bow or cap.
    var sprite = when {
        pet.wearing == Item.CROWN -> stamp(art.body, CROWN, 4, art.capY)
        pet.wearing == Item.WITCH_HAT -> stamp(art.body, WITCH_HAT, 0, art.capY - 2)
        pet.gender == Gender.GIRL -> stamp(art.body, art.bow, art.bowX, art.bowY)
        else -> stamp(art.body, art.cap, 0, art.capY)
    }
    if (stage == Stage.ADULT) {
        sprite = when (pet.personality()) {
            Personality.ANGEL -> stamp(sprite, HALO, 0, 0)
            Personality.IMP -> stampPair(sprite, HORN, 1, 3)
        }
    }

    val eye = when {
        asleep || eyesClosed -> CLOSED_EYE
        pet.mood == Mood.HAPPY -> HAPPY_EYE
        pet.mood == Mood.OKAY -> OPEN_EYE
        else -> SAD_EYE
    }
    val mouth = when {
        asleep -> SLEEPING_MOUTH
        pet.mood == Mood.HAPPY -> HAPPY_MOUTH
        pet.mood == Mood.OKAY -> OKAY_MOUTH
        else -> SAD_MOUTH
    }
    val mouthY = art.faceY + 3
    sprite = stampPair(sprite, eye, art.eyeX, art.faceY, shift = lookX)
    sprite = stamp(sprite, mouth, (SPRITE_WIDTH - mouth[0].length) / 2, mouthY)
    if (pet.wearing == Item.CAPE) sprite = addCape(sprite, mouthY + 2)
    if (pet.wearing == Item.SCARF) sprite = addScarf(sprite, mouthY + 2)
    if (pet.mood == Mood.HAPPY) sprite = stampPair(sprite, CHEEK, art.eyeX - 1, mouthY)
    if (pet.mood == Mood.SAD) sprite = stamp(sprite, listOf("B"), art.eyeX, mouthY) // tear
    return sprite
}

/** Colors two rows of the body, so the scarf fits every size of ghost. */
private fun addScarf(sprite: List<String>, y: Int) = sprite.mapIndexed { row, line ->
    if (row == y || row == y + 1) line.replace('W', 'X').replace('S', 'X') else line
}

/** Colors the outer edges of the body, from the neck down. */
private fun addCape(sprite: List<String>, y: Int) = sprite.mapIndexed { row, line ->
    val left = line.indexOfFirst { it != '.' }
    val right = line.indexOfLast { it != '.' }
    line.mapIndexed { column, old ->
        val isEdge = column < left + 3 || column > right - 3
        if (row >= y && old != '.' && (isEdge || row == y)) 'R' else old
    }.joinToString("")
}

/** Copies `top` onto `base` at (x, y). Empty pixels in `top` leave `base` as it was. */
private fun stamp(base: List<String>, top: List<String>, x: Int, y: Int) =
    base.mapIndexed { row, line ->
        val topLine = top.getOrNull(row - y) ?: return@mapIndexed line
        line.mapIndexed { column, old ->
            topLine.getOrNull(column - x)?.takeIf { it != '.' } ?: old
        }.joinToString("")
    }

private fun stampPair(
    base: List<String>, left: List<String>, x: Int, y: Int, shift: Int = 0,
): List<String> {
    val right = left.map { it.reversed() }
    val rightX = SPRITE_WIDTH - x - left[0].length
    return stamp(stamp(base, left, x + shift, y), right, rightX + shift, y)
}

val CANDLE_SPRITE = listOf(
    "..O..",
    ".OO..",
    ".OYO.",
    "OYYYO",
    "OYYYO",
    ".OYO.",
    ".CCC.",
    ".CCC.",
    ".CCC.",
)

val BALL_SPRITE = listOf(
    ".RRR.",
    "RRYRR",
    "RYYYR",
    "RRYRR",
    ".RRR.",
)

val Z_SPRITE = listOf(
    "ZZZZ",
    "..Z.",
    ".Z..",
    "ZZZZ",
)

val TOMBSTONE_SPRITE = listOf(
    "..TTTT..",
    ".TTTTTU.",
    "TTTTTTTU",
    "TTUTTUTU",
    "TTTTTTTU",
    "TTUUUUTU",
    "TTTTTTTU",
    "TTTTTTTU",
    "TTTTTTTU",
)

// '1' and '2' are shell until that many cracks have been made.
private val EGG = blankRows(2) + listOf(
    "......EEEE......",
    "....EEEEEEEE....",
    "...EEEGGEEEEE...",
    "..EEEEGGEEEEEF..",
    "..EEEEEEEEEEEF..",
    ".EEEEEEEEEEGGEF.",
    ".EEEEEEEEEEGGEF.",
    ".EE2E2E1E1E2E2F.",
    ".E2E2E1E1E2E2EF.",
    ".EEEEEEEEEEEEEF.",
    ".EEGGEEEEEEEEEF.",
    ".EEGGEEEEEEEEEF.",
    ".EEEEEEEEGGEEEF.",
    "..EEEEEEEGGEEF..",
    "..EEEEEEEEEEEF..",
    "...EEEEEEEEFF...",
    "....EEEEEFFF....",
    "......FFFF......",
)

fun eggSprite(cracks: Int) = EGG.map { line ->
    line.replace('1', if (cracks >= 1) 'K' else 'E')
        .replace('2', if (cracks >= 2) 'K' else 'E')
}

// === Dungeon ===

private val BAT = listOf(
    "VV..........VV",
    "VVV..V..V..VVV",
    "VVVV.VVVV.VVVV",
    "VVVVVYVVYVVVVV",
    "VVVVVVVVVVVVVV",
    "VV.VVVKKVVV.VV",
    "V...VVVVVV...V",
    ".....V..V.....",
)

private val SLIME = listOf(
    "....LLLLLL....",
    "..LLLLLLLLLL..",
    ".LLLLLLLLLLLQ.",
    ".LLKKLLLLKKLQ.",
    "LLLKKLLLLKKLLQ",
    "LLLLLLLLLLLLLQ",
    "LLLLLKKKKLLLLQ",
    "LLLLLLLLLLLLQQ",
    "QLLLLQLLLLQQQQ",
)

private val SPLIT_SLIME = listOf(
    "..LLL.....LLL.",
    ".LLLLL...LLLLL",
    ".LKLKL...LKLKL",
    "LLLLLL..LLLLLL",
    "QLLLLQ..QLLLLQ",
)

private val SPIDER = listOf(
    "U..U......U..U",
    ".U..UUUUUU..U.",
    "..UUUUUUUUUU..",
    "U.UURUUUURUU.U",
    ".UUUUUUUUUUUU.",
    "..UUUKKKKUUU..",
    ".U.UUUUUUUU.U.",
    "U..U.UUUU.U..U",
    "..U........U..",
)

private val MUSHROOM = listOf(
    "....RRRRRR....",
    "..RRRIIRRRRR..",
    ".RRRRIIRRRIIR.",
    "RIIRRRRRRRIIRR",
    "RIIRRRRRRRRRRR",
    "...IIIIIIII...",
    "...IKIIIIKI...",
    "...IIIIIIII...",
    "...IIIKKIII...",
    "...IIIIIIII...",
    "....IIIIII....",
)

private val WISP = listOf(
    ".......B......",
    "......BB......",
    ".....BBBB.....",
    "....BBBBBB....",
    "...BBBBBBBB...",
    "...BIIBBIIB...",
    "...BIKBBIKB...",
    "...BBBBBBBB...",
    "....BBKKBB....",
    ".....BBBB.....",
)

private val SKELETON = listOf(
    "...IIIIIIII...",
    "..IIIIIIIIII..",
    "..IKKIIIIKKI..",
    "..IKKIIIIKKI..",
    "..IIIIKKIIII..",
    "...IIIIIIII...",
    "...IKIKKIKI...",
    "......II......",
    "..IIIIIIIIII..",
    "..I..IIII..I..",
    "..I...II...I..",
    ".....IIII.....",
    "....I....I....",
)

private val PUMPKIN_KING = listOf(
    "...Y..YY..Y...",
    "...YYYYYYYY...",
    "...YRYYYYRY...",
    "..OOOOOOOOOO..",
    ".OOOOOOOOOOOO.",
    "OOOKOOOOOOKOOO",
    "OOKKKOOOOKKKOO",
    "OOOOOOKKOOOOOO",
    "OOKOOOOOOOOKOO",
    "OOKKOKKKKOKKOO",
    "OOOKKKKKKKKOOO",
    ".OOOOOOOOOOOO.",
    "..OOOOOOOOOO..",
)

private val VAMPIRE = listOf(
    "...VVVVVVVV...",
    "..VVVVVVVVVV..",
    "..VVIVVVVIVV..",
    "..VIIIVVIIIV..",
    "..IIIIIIIIII..",
    "..IRRIIIIRRI..",
    "..IIIIIIIIII..",
    "R.IIIKKKKIII.R",
    "RR.IIIIIIII.RR",
    "RRRRVVVVVVRRRR",
    "RRRVVVIIVVVRRR",
    "RRRVVVVVVVVRRR",
    "RR.VVV..VVV.RR",
)

fun enemySprite(enemy: Enemy, isSplit: Boolean = false) = when (enemy) {
    Enemy.BAT -> BAT
    Enemy.SLIME -> if (isSplit) SPLIT_SLIME else SLIME
    Enemy.SPIDER -> SPIDER
    Enemy.MUSHROOM -> MUSHROOM
    Enemy.WISP -> WISP
    Enemy.SKELETON -> SKELETON
    Enemy.PUMPKIN_KING -> PUMPKIN_KING
    Enemy.VAMPIRE -> VAMPIRE
}

// The nine places a die can have a dot, row by row, for 1 to 6.
private val DOTS = listOf(
    "....x....", "x.......x", "x...x...x", "x.x...x.x", "x.x.x.x.x", "x.xx.xx.x",
)

/** A 7x7 die. `side` is the palette letter for its color. */
fun dieSprite(roll: Int, side: Char) = List(7) { row ->
    List(7) { column ->
        val isDot = row % 2 == 1 && column % 2 == 1 &&
            DOTS[roll - 1][row / 2 * 3 + column / 2] == 'x'
        if (isDot) 'K' else side
    }.joinToString("")
}

/** Draws a sprite at (x, y), measured in art pixels. `color` is for the ghost's body. */
fun Canvas.drawSprite(
    paint: Paint, sprite: List<String>, x: Int, y: Int, scale: Int,
    color: GhostColor = GhostColor.WHITE, alpha: Float = 1f,
) {
    sprite.forEachIndexed { row, line ->
        line.forEachIndexed { column, letter ->
            paint.color = when (letter) {
                'W' -> color.body
                'S' -> color.shadow
                else -> PALETTE[letter] ?: return@forEachIndexed // '.' draws nothing
            }
            paint.alpha = (alpha * 255).toInt()
            val left = ((x + column) * scale).toFloat()
            val top = ((y + row) * scale).toFloat()
            drawRect(left, top, left + scale, top + scale, paint)
        }
    }
}
