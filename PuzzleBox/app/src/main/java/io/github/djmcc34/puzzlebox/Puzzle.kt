package io.github.djmcc34.puzzlebox

/** What the digit keys do in a puzzle. */
enum class Digits { ARROWS, NUMBERS, DIRECTIONS }

/** In the engine's order; see generated-games.h. [start] is the size a first game has. */
enum class Puzzle(val title: Int, val goal: Int, val help: Int, val start: String, val digits: Digits = Digits.ARROWS) {
    BRIDGES(R.string.bridges, R.string.bridges_goal, R.string.bridges_help, "7x7i30e10m2d0"),
    DOMINOSA(R.string.dominosa, R.string.dominosa_goal, R.string.dominosa_help, "3dt", Digits.NUMBERS),
    INERTIA(R.string.inertia, R.string.inertia_goal, R.string.inertia_help, "10x8", Digits.DIRECTIONS),
    LIGHT_UP(R.string.lightup, R.string.lightup_goal, R.string.lightup_help, "7x7b20s3d0"),
    NET(R.string.net, R.string.net_goal, R.string.net_help, "5x5"),
    PEGS(R.string.pegs, R.string.pegs_goal, R.string.pegs_help, "7x7cross"),
    SINGLES(R.string.singles, R.string.singles_goal, R.string.singles_help, "5x5de"),
    TENTS(R.string.tents, R.string.tents_goal, R.string.tents_help, "8x8de"),
    TOWERS(R.string.towers, R.string.towers_goal, R.string.towers_help, "4de", Digits.NUMBERS),
    UNRULY(R.string.unruly, R.string.unruly_goal, R.string.unruly_help, "8x8dt"),
}

/** The engine's key for a digit. The phone has 1 at the top left, a computer's number pad has 7 there. */
fun digitKey(digit: Int, digits: Digits): Int? = when (digits) {
    Digits.NUMBERS -> if (digit == 0) Engine.CLEAR else '0'.code + digit
    Digits.DIRECTIONS -> when (digit) {
        0 -> null
        5 -> Engine.SELECT
        else -> Engine.KEYPAD or ('0'.code + "7894561230"[digit - 1].digitToInt())
    }
    Digits.ARROWS -> when (digit) {
        2 -> Engine.UP
        8 -> Engine.DOWN
        4 -> Engine.LEFT
        6 -> Engine.RIGHT
        5 -> Engine.SELECT
        else -> null
    }
}
