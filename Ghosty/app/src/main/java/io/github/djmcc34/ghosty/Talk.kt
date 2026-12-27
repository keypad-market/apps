package io.github.djmcc34.ghosty

import kotlin.random.Random

// What the ghost says is in assets/lines.txt, which also explains how to write there. This file picks from it.

const val HUNGRY_BELOW = 30f
const val BORED_BELOW = 30f
const val RECENT_LINES = 60 // not said again while there is anything else to say
private const val FAVORITE_CHANCE = 0.25f

/** What can happen, as named in lines.txt. */
enum class Situation { HELLO, IDLE, ASK, SLEEP, FED, FULL, WON, LOST, HOME, BOSS, KNOCKOUT, WEAR }

/** One of the choices under a question. */
data class Answer(val label: String, val happiness: Int, val reply: String)

/** `conditions` must all be true for the ghost to say it. */
data class Line(
    val situation: Situation,
    val conditions: Set<String>,
    val text: String,
    val answers: List<Answer> = emptyList(),
)

/** Candles, because that is what a ghost eats. The order decides every ghost's favorite, so only add at the end. */
enum class Food(val label: String) {
    VANILLA("vanilla candle"),
    PUMPKIN("pumpkin candle"),
    HONEY("honey candle"),
    CINNAMON("cinnamon candle"),
    MINT("mint candle"),
    BIRTHDAY("birthday candle"),
    LAVENDER("lavender candle"),
}

/** Follows from the moment of birth, so ghosts from before there were favorites have one too. */
val Pet.favorite get() = Food.entries[Math.floorMod(bornAt / 1000, Food.entries.size)]

fun Pet.nextMeal(random: Random = Random) =
    if (random.nextFloat() < FAVORITE_CHANCE) favorite else Food.entries.random(random)

fun timeOfDay(hour: Int) = when {
    isNight(hour) -> "night"
    hour < 12 -> "morning"
    hour < 17 -> "afternoon"
    else -> "evening"
}

/** Every condition of lines.txt that is true for this ghost right now. */
fun Pet.facts(now: Long, hour: Int, fast: Boolean = FAST_MODE): Set<String> = buildSet {
    add(mood.name.lowercase())
    add(timeOfDay(hour))
    val stage = stage(now, fast)
    add(stage.name.lowercase())
    if (stage == Stage.ADULT) add(personality(fast).name.lowercase())
    if (hunger < HUNGRY_BELOW) add("hungry")
    if (happiness < BORED_BELOW) add("bored")
    if (wins > 0) add("champion")
    wearing?.let {
        add("dressed")
        add(it.name.lowercase())
    }
}

/** What goes into the {blanks}. */
fun Pet.blanks(now: Long, meal: Food? = null, rooms: Int = 0, fast: Boolean = FAST_MODE): Map<String, String> = buildMap {
    put("name", name)
    put("favorite", favorite.label)
    val days = ageInDays(now, fast).toInt()
    put("days", if (days == 1) "1 day" else "$days days")
    put("rooms", if (rooms == 1) "1 room" else "$rooms rooms")
    meal?.let { put("food", it.label) }
    wearing?.let { put("item", it.label.lowercase()) }
}

fun fill(text: String, blanks: Map<String, String>) =
    blanks.entries.fold(text) { filled, (blank, value) -> filled.replace("{$blank}", value) }
        .replaceFirstChar { it.uppercase() }

/** Throws IllegalArgumentException with the line number if something in the file is wrong. */
fun parseLines(file: String): List<Line> {
    val lines = mutableListOf<Line>()
    var situation: Situation? = null
    var conditions = emptySet<String>()
    file.lines().forEachIndexed { i, raw ->
        val text = raw.trim()
        fun <T> need(value: T?): T = requireNotNull(value) { "lines.txt, line ${i + 1}: $text" }
        when {
            text.isEmpty() || text.startsWith("#") -> Unit
            text.startsWith("==") -> {
                val words = text.trim('=', ' ').split(",").map { it.trim() }
                situation = need(Situation.entries.find { it.name.lowercase() == words[0] })
                conditions = words.drop(1).toSet()
            }
            text.startsWith(">") -> {
                val parts = text.drop(1).split("|").map { it.trim() }
                need(parts.takeIf { it.size == 3 })
                val question = need(lines.lastOrNull()?.takeIf { it.situation == Situation.ASK })
                lines[lines.lastIndex] =
                    question.copy(answers = question.answers + Answer(parts[0], need(parts[1].toIntOrNull()), parts[2]))
            }
            else -> lines += Line(need(situation), conditions, text)
        }
    }
    return lines
}

/** A line that fits the moment and was not said lately. The better it fits, the likelier it is. */
fun pickLine(
    lines: List<Line>, situation: Situation, facts: Set<String>, recent: List<Int>, random: Random = Random,
): Line? {
    val fitting = lines.filter { it.situation == situation && facts.containsAll(it.conditions) }
    val fresh = fitting.filter { it.text.hashCode() !in recent }
    if (fresh.isEmpty()) return fitting.minByOrNull { recent.lastIndexOf(it.text.hashCode()) } // said longest ago
    val weights = fresh.map { 1 + 2 * it.conditions.size }
    var left = random.nextInt(weights.sum())
    return fresh[weights.indexOfFirst { left -= it; left < 0 }]
}

/** Newest last. */
fun remember(recent: List<Int>, line: Line) = (recent - line.text.hashCode() + line.text.hashCode()).takeLast(RECENT_LINES)
