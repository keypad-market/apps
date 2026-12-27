package io.github.djmcc34.ghosty

import java.util.TimeZone

// Set to true while testing: a day then passes in under 3 minutes, for both stats and age.
const val FAST_MODE = false
const val FAST_MODE_SPEED = 600f

// Points lost per hour.
const val HUNGER_LOST_PER_HOUR = 8f
const val HAPPINESS_LOST_PER_HOUR = 6f

const val SLEEP_HOUR = 22
const val WAKE_HOUR = 7
const val NIGHT_DECAY = 0.5f // stats drop at half speed while the ghost sleeps

const val FEED_AMOUNT = 20f
const val WIN_AMOUNT = 20f
const val LOSE_AMOUNT = 8f

const val HAPPINESS_PER_ROOM = 6f // for leaving the dungeon on your own feet
const val KNOCKED_OUT_COST = 20f // from both stats

const val HAPPY_FROM = 60f
const val SAD_BELOW = 30f
const val FULL_FROM = 95f

const val KID_AT_DAYS = 1f
const val ADULT_AT_DAYS = 7f
const val IMP_FROM_SAD_SHARE = 0.4f // share of childhood spent sad

const val MIN_ALPHA = 0.3f // never fully invisible

const val MILLIS_PER_HOUR = 3_600_000f
const val MILLIS_PER_DAY = 24 * MILLIS_PER_HOUR

enum class Mood { HAPPY, OKAY, SAD }

enum class Stage(val label: String) { BABY("Baby"), KID("Kid"), ADULT("Adult") }

enum class Personality(val label: String) { ANGEL("Angel"), IMP("Imp") }

enum class Gender(val label: String) { GIRL("Girl"), BOY("Boy") }

enum class GhostColor(val label: String, val body: Int, val shadow: Int) {
    WHITE("White", 0xFFF0F0FF.toInt(), 0xFFB8B8E0.toInt()),
    MINT("Mint", 0xFFB8F5D0.toInt(), 0xFF7CC9A0.toInt()),
    BLUE("Blue", 0xFFB0DCFF.toInt(), 0xFF78A8DC.toInt()),
    PURPLE("Purple", 0xFFD8BCFF.toInt(), 0xFFA484D8.toInt()),
    YELLOW("Yellow", 0xFFFFF0A8.toInt(), 0xFFD8BC68.toInt()),
}

/** Loot from the dungeon. What each one does is in Battle.kt. */
enum class Item(val label: String, val effect: String) {
    SCARF("Scarf", "+1 HP"),
    WITCH_HAT("Witch hat", "spook works 1 lower"),
    CROWN("Crown", "+1 reroll"),
    CAPE("Cape", "+1 attack after guard"),
}

fun isNight(hour: Int) = hour >= SLEEP_HOUR || hour < WAKE_HOUR

/** The next time after `time` that the ghost falls asleep or wakes up. */
private fun nextSleepChange(time: Long, zone: TimeZone): Long {
    val hour = MILLIS_PER_HOUR.toLong()
    val timeOfDay = Math.floorMod(time + zone.getOffset(time), 24 * hour)
    val change = when {
        timeOfDay < WAKE_HOUR * hour -> WAKE_HOUR * hour
        timeOfDay < SLEEP_HOUR * hour -> SLEEP_HOUR * hour
        else -> (24 + WAKE_HOUR) * hour
    }
    return time + change - timeOfDay
}

private fun hourOfDay(time: Long, zone: TimeZone) =
    Math.floorMod(time + zone.getOffset(time), MILLIS_PER_DAY.toLong()).toInt() / MILLIS_PER_HOUR.toInt()

private fun speed(fast: Boolean) = if (fast) FAST_MODE_SPEED else 1f

/** The ghost's state and rules. Both stats go from 0 to 100, where 100 is best. */
data class Pet(
    val name: String,
    val color: GhostColor,
    val gender: Gender,
    val bornAt: Long, // milliseconds, from System.currentTimeMillis()
    val hunger: Float = 80f, // shown as "Food"
    val happiness: Float = 80f,
    val sadMillis: Long = 0, // time spent sad before growing up
    val items: Set<Item> = emptySet(),
    val wearing: Item? = null,
    val wins: Int = 0, // bosses beaten
) {

    /** The ghost feels as good as its worst stat. */
    private val wellbeing get() = minOf(hunger, happiness)

    val mood
        get() = when {
            wellbeing >= HAPPY_FROM -> Mood.HAPPY
            wellbeing >= SAD_BELOW -> Mood.OKAY
            else -> Mood.SAD
        }

    /** Solid at 50 or above, then fades down to MIN_ALPHA at 0. */
    val alpha get() = MIN_ALPHA + (1 - MIN_ALPHA) * (wellbeing / 50).coerceAtMost(1f)

    val isFull get() = hunger >= FULL_FROM

    fun ageInDays(now: Long, fast: Boolean = FAST_MODE) =
        (now - bornAt).coerceAtLeast(0) / MILLIS_PER_DAY * speed(fast)

    fun stage(now: Long, fast: Boolean = FAST_MODE): Stage {
        val age = ageInDays(now, fast)
        return when {
            age >= ADULT_AT_DAYS -> Stage.ADULT
            age >= KID_AT_DAYS -> Stage.KID
            else -> Stage.BABY
        }
    }

    /** What the ghost grows into. Only final, and only shown, once it is an adult. */
    fun personality(fast: Boolean = FAST_MODE) =
        if (sadMillis >= IMP_FROM_SAD_SHARE * childhoodMillis(fast)) Personality.IMP
        else Personality.ANGEL

    fun feed() = copy(hunger = (hunger + FEED_AMOUNT).coerceAtMost(100f))

    fun play(won: Boolean): Pet {
        val amount = if (won) WIN_AMOUNT else LOSE_AMOUNT
        return copy(happiness = (happiness + amount).coerceAtMost(100f))
    }

    fun answered(happinessChange: Int) =
        copy(happiness = (happiness + happinessChange).coerceIn(0f, 100f))

    /** Back from the dungeon, wearing the newest find. */
    fun cameHome(roomsCleared: Int, loot: List<Item>, beatBoss: Boolean) = copy(
        happiness = (happiness + HAPPINESS_PER_ROOM * roomsCleared).coerceAtMost(100f),
        items = items + loot,
        wearing = loot.lastOrNull() ?: wearing,
        wins = if (beatBoss) wins + 1 else wins,
    )

    fun knockedOut() = copy(
        hunger = (hunger - KNOCKED_OUT_COST).coerceAtLeast(0f),
        happiness = (happiness - KNOCKED_OUT_COST).coerceAtLeast(0f),
    )

    /** Changes to the next item, with "nothing" as one of the choices. */
    fun wearNext(): Pet {
        val choices = listOf(null) + items.sorted()
        return copy(wearing = choices[(choices.indexOf(wearing) + 1) % choices.size])
    }

    /** Returns the pet as it is at time `to`, if it was last correct at time `from`. */
    fun updated(
        from: Long, to: Long, fast: Boolean = FAST_MODE, zone: TimeZone = TimeZone.getDefault(),
    ): Pet {
        var pet = this
        // A save from before the ghost was born means the clock was wrong then: nothing has passed.
        var time = if (from < bornAt) to else from
        // One step per stretch of day or night. If the clock was set backwards there are none.
        while (time < to) {
            val stepEnd = minOf(to, nextSleepChange(time, zone))
            val nightSpeed = if (isNight(hourOfDay(time, zone))) NIGHT_DECAY else 1f
            pet = pet.decayed(time, stepEnd, nightSpeed * speed(fast), fast)
            time = stepEnd
        }
        return pet
    }

    private fun decayed(from: Long, to: Long, decaySpeed: Float, fast: Boolean): Pet {
        val hours = (to - from) / MILLIS_PER_HOUR * decaySpeed

        val hoursUntilSad = minOf(
            (hunger - SAD_BELOW) / HUNGER_LOST_PER_HOUR,
            (happiness - SAD_BELOW) / HAPPINESS_LOST_PER_HOUR,
        ).coerceAtLeast(0f)
        val sadFrom = from + (hoursUntilSad * MILLIS_PER_HOUR / decaySpeed).toLong()
        val sadUntil = minOf(to, bornAt + childhoodMillis(fast)) // only childhood counts

        return copy(
            hunger = (hunger - HUNGER_LOST_PER_HOUR * hours).coerceAtLeast(0f),
            happiness = (happiness - HAPPINESS_LOST_PER_HOUR * hours).coerceAtLeast(0f),
            sadMillis = sadMillis + (sadUntil - sadFrom).coerceAtLeast(0),
        )
    }

    private fun childhoodMillis(fast: Boolean) =
        (ADULT_AT_DAYS * MILLIS_PER_DAY / speed(fast)).toLong()
}
