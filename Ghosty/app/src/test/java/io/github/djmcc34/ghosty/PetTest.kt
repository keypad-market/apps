package io.github.djmcc34.ghosty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

private fun pet(hunger: Float, happiness: Float, sadMillis: Long = 0) =
    Pet("Boo", GhostColor.MINT, Gender.GIRL, bornAt = 0, hunger, happiness, sadMillis)

class PetTest {
    @Test
    fun ageRoundsToNearestTenthOfADay() {
        fun age(now: Long) = String.format(Locale.US, "%.1f", pet(80f, 80f).ageInDays(now, fast = false))
        assertEquals("0.0", age(0))
        assertEquals("0.0", age(HOUR))
        assertEquals("0.1", age(2 * HOUR))
        assertEquals("1.5", age(36 * HOUR))
        assertEquals("0.0", age(-HOUR)) // clock set backwards
    }

    @Test
    fun growsUp() {
        val pet = pet(80f, 80f)
        assertEquals(Stage.BABY, pet.stage(DAY - HOUR, fast = false))
        assertEquals(Stage.KID, pet.stage(DAY, fast = false))
        assertEquals(Stage.KID, pet.stage(7 * DAY - HOUR, fast = false))
        assertEquals(Stage.ADULT, pet.stage(7 * DAY, fast = false))
        assertEquals(Stage.KID, pet.stage(DAY / 600, fast = true))
    }

    // Times are in UTC and start at midnight, so 8 * HOUR is 8 in the morning.
    private fun Pet.after(from: Long, to: Long, fast: Boolean = false) =
        updated(from, to, fast, TimeZone.getTimeZone("UTC"))

    @Test
    fun statsDropWithTimeButStopAtZero() {
        val pet = pet(100f, 100f)
        assertEquals(pet(92f, 94f), pet.after(8 * HOUR, 9 * HOUR))
        assertEquals(0f, pet.after(0, 1000 * HOUR).hunger, 0f)
        assertEquals(pet, pet.after(HOUR, 0)) // clock set backwards
        assertEquals(20f, pet.after(8 * HOUR, 8 * HOUR + 60_000, fast = true).hunger, 0.01f)
    }

    @Test
    fun statsDropAtHalfSpeedAtNight() {
        val pet = pet(100f, 100f)
        assertEquals(64f, pet.after(22 * HOUR, 31 * HOUR).hunger, 0.01f) // 10 PM to 7 AM
        assertEquals(88f, pet.after(21 * HOUR, 23 * HOUR).hunger, 0.01f) // an hour of each
        // From 34 it takes an hour of night to get below 30, so one of these two hours is sad.
        assertEquals(HOUR, pet(34f, 100f).after(22 * HOUR, 24 * HOUR).sadMillis)
        // The same moment is night in one place and day in another.
        val dayInTokyo = pet.updated(0, HOUR, fast = false, TimeZone.getTimeZone("GMT+9"))
        assertEquals(92f, dayInTokyo.hunger, 0.01f)
    }

    @Test
    fun onlySadChildhoodTimeIsCounted() {
        // Hunger goes from 70 to 30 in 5 hours, so 3 of these 8 hours are sad.
        assertEquals(3 * HOUR, pet(70f, 100f).after(8 * HOUR, 16 * HOUR).sadMillis)
        // Already sad, and grows up halfway through.
        assertEquals(HOUR, pet(0f, 0f).after(7 * DAY - HOUR, 7 * DAY + HOUR).sadMillis)
        assertEquals(0, pet(0f, 0f).after(8 * DAY, 9 * DAY).sadMillis)
        // Many small steps add up to the same as one big one.
        var stepped = pet(70f, 100f)
        for (minute in 480L until 960L) stepped = stepped.after(minute * 60_000, (minute + 1) * 60_000)
        assertEquals(3f, stepped.sadMillis / HOUR.toFloat(), 0.02f)
    }

    @Test
    fun childhoodDecidesPersonality() {
        assertEquals(Personality.ANGEL, pet(80f, 80f, sadMillis = 2 * DAY).personality(fast = false))
        assertEquals(Personality.IMP, pet(80f, 80f, sadMillis = 3 * DAY).personality(fast = false))
    }

    @Test
    fun careStopsAtHundredAndWinningIsBetter() {
        assertEquals(pet(100f, 100f), pet(95f, 95f).feed().play(won = true))
        assertTrue(pet(50f, 50f).play(won = true).happiness > pet(50f, 50f).play(won = false).happiness)
    }

    @Test
    fun neglectedGhostFadesThenRecovers() {
        var pet = pet(0f, 0f)
        assertEquals(Mood.SAD, pet.mood)
        assertEquals(MIN_ALPHA, pet.alpha, 0.001f)
        repeat(3) { pet = pet.feed().play(won = true) }
        assertEquals(Mood.HAPPY, pet.mood)
        assertEquals(1f, pet.alpha, 0.001f)
    }

    @Test
    fun sleepsAtNight() {
        assertTrue(isNight(22))
        assertTrue(isNight(6))
        assertFalse(isNight(7))
        assertFalse(isNight(21))
    }

    @Test
    fun spritesAre16By20() {
        val ghosts = Stage.entries.flatMap { stage ->
            Gender.entries.flatMap { gender ->
                listOf(0f, 40f, 80f).map { ghostSprite(pet(it, it).copy(gender = gender), stage) }
            }
        }
        for (sprite in ghosts + listOf(eggSprite(0), eggSprite(2))) {
            assertEquals(20, sprite.size)
            assertTrue(sprite.all { it.length == SPRITE_WIDTH })
        }
    }

    @Test
    fun aSaveFromBeforeBirthCostsNothing() {
        val pet = Pet("Boo", GhostColor.MINT, Gender.GIRL, bornAt = 1_000_000_000_000, 80f, 80f)
        assertEquals(pet, pet.updated(from = 5, to = 1_000_000_000_000 + HOUR, fast = false))
    }
}
