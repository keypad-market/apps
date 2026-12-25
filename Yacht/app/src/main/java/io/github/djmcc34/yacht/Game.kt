package io.github.djmcc34.yacht

import kotlin.random.Random

const val DICE = 5
const val ROLLS = 3
const val MAX_PLAYERS = 4

/** The 12 classic categories, in scorecard order. */
enum class Category {
    ONES, TWOS, THREES, FOURS, FIVES, SIXES, FULL_HOUSE, FOUR_OF_A_KIND, LITTLE_STRAIGHT, BIG_STRAIGHT, CHOICE, YACHT;

    fun score(dice: List<Int>): Int {
        val counts = dice.groupingBy { it }.eachCount()
        return when (this) {
            FULL_HOUSE -> if (counts.values.sorted() == listOf(2, 3)) dice.sum() else 0
            FOUR_OF_A_KIND -> 4 * (counts.entries.find { it.value >= 4 }?.key ?: 0)
            LITTLE_STRAIGHT -> if (dice.sorted() == listOf(1, 2, 3, 4, 5)) 30 else 0
            BIG_STRAIGHT -> if (dice.sorted() == listOf(2, 3, 4, 5, 6)) 30 else 0
            CHOICE -> dice.sum()
            YACHT -> if (counts.size == 1) 50 else 0
            else -> (ordinal + 1) * (counts[ordinal + 1] ?: 0)
        }
    }
}

/** One game for 1 to 4 players. Plain Kotlin, so it can be unit tested. */
class Game(val players: Int, private val random: Random = Random.Default) {
    /** Points per player and category, null while open. */
    val scores = List(players) { arrayOfNulls<Int>(Category.entries.size) }
    var player = 0
        private set
    var dice = List(DICE) { 1 }
        private set
    val held = BooleanArray(DICE)
    var rolls = 0
        private set

    /** The last score, until the next roll. */
    private class Scored(val player: Int, val category: Int, val held: List<Boolean>, val rolls: Int)
    private var scored: Scored? = null

    val over get() = scores.all { card -> card.none { it == null } }
    val inProgress get() = !over && (rolls > 0 || scores[0].any { it != null })
    val canRoll get() = !over && rolls < ROLLS && !(rolls > 0 && held.all { it })
    val canUndo get() = scored != null

    fun total(player: Int) = scores[player].sumOf { it ?: 0 }

    /** What the dice would score, or null if the category is taken or nothing was rolled. */
    fun preview(category: Category) =
        if (rolls == 0 || scores[player][category.ordinal] != null) null else category.score(dice)

    fun roll(): Boolean {
        if (!canRoll) return false
        dice = dice.mapIndexed { i, die -> if (held[i]) die else random.nextInt(1, 7) }
        rolls++
        scored = null
        return true
    }

    fun toggle(die: Int): Boolean {
        if (rolls == 0 || rolls == ROLLS) return false
        held[die] = !held[die]
        return true
    }

    fun score(category: Category): Boolean {
        val points = preview(category) ?: return false
        scores[player][category.ordinal] = points
        scored = Scored(player, category.ordinal, held.toList(), rolls)
        player = (player + 1) % players
        rolls = 0
        held.fill(false)
        return true
    }

    /** Takes back the last score. The dice are still the ones it was made with. */
    fun undo(): Boolean {
        val last = scored ?: return false
        player = last.player
        scores[player][last.category] = null
        rolls = last.rolls
        last.held.forEachIndexed { i, h -> held[i] = h }
        scored = null
        return true
    }

    private fun bits(flags: List<Boolean>) = flags.joinToString("") { if (it) "1" else "0" }

    fun save() = listOf(
        scores.joinToString("/") { card -> card.joinToString(",") { it?.toString() ?: "-" } },
        player, dice.joinToString(""), bits(held.toList()), rolls,
        scored?.let { "${it.player},${it.category},${bits(it.held)},${it.rolls}" } ?: "-",
    ).joinToString(";")

    companion object {
        /** Null if the text is not a valid save. */
        fun load(saved: String, random: Random = Random.Default): Game? = runCatching {
            val f = saved.split(";")
            val cards = f[0].split("/").map { card -> card.split(",").map { if (it == "-") null else it.toInt() } }
            require(cards.size in 1..MAX_PLAYERS && cards.all { it.size == Category.entries.size })
            fun bits(s: String) = s.map { it == '1' }.also { require(it.size == DICE) }
            Game(cards.size, random).apply {
                cards.forEachIndexed { p, card -> card.forEachIndexed { c, points -> scores[p][c] = points } }
                player = f[1].toInt().also { require(it in cards.indices) }
                dice = f[2].map { it.digitToInt() }.also { require(it.size == DICE && it.all { die -> die in 1..6 }) }
                bits(f[3]).forEachIndexed { i, h -> held[i] = h }
                rolls = f[4].toInt().also { require(it in 0..ROLLS) }
                if (f[5] != "-") {
                    val (p, c, h, r) = f[5].split(",")
                    scored = Scored(p.toInt(), c.toInt(), bits(h), r.toInt())
                    require(p.toInt() in cards.indices && c.toInt() in Category.entries.indices)
                }
            }
        }.getOrNull()
    }
}
