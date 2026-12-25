package io.github.djmcc34.beathopper

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

const val SAMPLE_RATE = 22050

/** Extra beats of music after the finish, to fade out. */
private const val TAIL = 4

/** How late the small notes between the half beats come, in beats. The half beats are exact: those are the jumps. */
private const val SWING = 0.04

/** Loudness of a whole song, as the root of its mean square. */
private const val LOUDNESS = 0.14

private val ONE = intArrayOf(0, 3, 7, 10)
private val FOUR = intArrayOf(5, 9, 12, 15)
private val FIVE = intArrayOf(7, 11, 14, 17)
private val SIX = intArrayOf(8, 12, 15, 19)
private val SEVEN = intArrayOf(10, 14, 17, 20)

/** The style of a song. A chord lasts four beats and is given in steps up from the root. */
enum class Groove(val chords: List<IntArray>) {
    /** A kick on every beat and a bass that jumps octaves. */
    DISCO(listOf(ONE, SEVEN, SIX, FIVE)),

    /** Drums at half speed, a wah keyboard and a lazy bass. */
    STRUT(listOf(ONE, ONE, FOUR, SEVEN)),

    /** A jumpy bass, chopped chords and a busy snare. */
    TIGHT(listOf(ONE, FOUR, ONE, FIVE)),
}

/** Which note of the chord the tune plays next. */
private val LICK = intArrayOf(0, 1, 2, 3, 2, 3, 1, 0, 2, 3, 2, 1, 3, 2, 0, 1)

/** Steps above the root that a quick note before the tune may have. */
private val SCALE = setOf(0, 3, 5, 7, 10)

/** Original music made from the level itself: the electric piano plays wherever the cube should take off or flip. */
fun compose(level: Level): ShortArray {
    val band = Band(level)
    val chords = level.groove.chords
    for (n in level.beats.indices) {
        val chord = chords[n / 4 % 4]
        // The song builds up. Every fourth section has no bass, to breathe.
        val section = n / SECTION
        val bass = section % 4 != 3
        when (level.groove) {
            Groove.DISCO -> band.disco(n, chord, bass, section)
            Groove.STRUT -> band.strut(n, chord, bass, section)
            Groove.TIGHT -> band.tight(n, chord, bass, section)
        }
    }
    level.beats.indices.flatMap { n -> level.notesAt(n).map { n + it } }.forEachIndexed { i, beat ->
        val chord = chords[beat.toInt() / 4 % 4]
        val step = chord[LICK[i % LICK.size]] % 12 + 12
        band.piano(beat, step, 0.9, 1.9, 0.35)
        if (i % 4 == 3 && beat > 1) {
            val below = if ((step - 2 - chord[0]).mod(12) in SCALE) step - 2 else step - 3
            band.piano(beat - 0.25 + SWING, below, 0.2, 1.9, 0.14)
        }
    }
    val end = level.beats.length.toDouble()
    band.kick(end, 0.6)
    band.bass(end, -12, 0.5, 1.2)
    band.chord(end, ONE, 0.14, 1.6)
    return band.record()
}

fun framesPerBeat(level: Level): Double = SAMPLE_RATE * 60.0 / level.bpm

private class Band(level: Level) {
    private val root = level.root
    private val perBeat = framesPerBeat(level)
    private val out = FloatArray(((level.beats.length + TAIL) * perBeat).toInt())

    /** Each different sound is made once: a phone needs many seconds to work out every note anew. */
    private val sounds = HashMap<String, FloatArray>()

    fun disco(n: Int, chord: IntArray, bass: Boolean, section: Int) {
        val low = chord[0] % 12 - 12
        kick(n.toDouble(), 0.62)
        if (n % 2 == 1) snare(n.toDouble(), 0.26)
        hat(n + 0.5, 0.15, open = true)
        hat(late(n, 1), 0.05)
        hat(late(n, 3), 0.06)
        if (bass) {
            bass(n.toDouble(), low, 0.44, 0.2)
            bass(n + 0.5, low + 12, 0.34, 0.18)
            if (n % 4 == 3) bass(late(n, 3), low + 10, 0.24, 0.12)
        }
        if (n % 4 == 0) chord(n.toDouble(), chord, 0.085, 0.5)
        else if (section > 0) {
            if (n % 4 == 2) chord(late(n, 3), chord, 0.07, 0.18) else chord(n + 0.5, chord, 0.075, 0.18)
        }
        if (section > 1) for (k in 1..3 step 2) wah(late(n, k), chord[(n + k) % 4] % 12 + 12, 0.05, 1)
    }

    fun strut(n: Int, chord: IntArray, bass: Boolean, section: Int) {
        val low = chord[0] % 12 - 12
        val half = n + 0.5
        when (n % 8) {
            0, 4 -> kick(n.toDouble(), 0.7)
            1 -> kick(half, 0.5)
            2, 6 -> snare(n.toDouble(), 0.44)
            3, 5 -> snare(half, 0.07)
            7 -> kick(n.toDouble(), 0.45)
        }
        hat(n.toDouble(), 0.12)
        hat(half + 0.03, 0.08, open = n % 8 == 7)
        if (bass) when (n % 8) {
            0, 4 -> bass(n.toDouble(), low, 0.55, 0.34)
            1 -> bass(half, low, 0.36, 0.34)
            2 -> bass(half, low + 10, 0.34, 0.34)
            3 -> {
                bass(n.toDouble(), low + 12, 0.34, 0.34)
                bass(half, low + 7, 0.28, 0.34)
            }
            5 -> bass(half, low + 3, 0.32, 0.34)
            6 -> bass(half, low + 5, 0.32, 0.34)
            7 -> {
                bass(n.toDouble(), low + 7, 0.32, 0.34)
                bass(half, low + 10, 0.28, 0.34)
            }
        }
        if (n % 4 == 0) chord(n.toDouble(), chord, 0.075, 0.9)
        if (section > 0) for (k in WAHS[n % 4]) {
            for (i in 1..2) wah(late(n, k), chord[i] % 12 + 12, 0.075, (n + k) % 4)
        }
    }

    fun tight(n: Int, chord: IntArray, bass: Boolean, section: Int) {
        val low = chord[0] % 12 - 12
        kick(n.toDouble(), if (n % 2 == 0) 0.6 else 0.4)
        if (n % 4 == 2) kick(late(n, 3), 0.4)
        if (n % 2 == 1) {
            snare(n.toDouble(), 0.34)
            snare(late(n, 3), 0.07)
        } else snare(late(n, 1), 0.06)
        hat(n.toDouble(), 0.1)
        hat(late(n, 1), 0.04)
        hat(n + 0.5, 0.12, open = n % 4 == 3)
        hat(late(n, 3), 0.05)
        if (bass) when (n % 4) {
            0 -> {
                bass(n.toDouble(), low, 0.5)
                bass(late(n, 3), low + 12, 0.32)
            }
            1 -> {
                bass(n + 0.5, low, 0.36)
                bass(late(n, 3), low - 2, 0.26)
            }
            2 -> {
                bass(n.toDouble(), low, 0.46)
                bass(late(n, 1), low, 0.2)
                bass(late(n, 3), low + 7, 0.3)
            }
            3 -> {
                bass(n.toDouble(), low + 10, 0.3)
                bass(n + 0.5, low + 12, 0.32)
                bass(late(n, 3), low + 11, 0.24)
            }
        }
        if (section > 0) for (k in CHOPS[n % 4]) chord(late(n, k), chord, 0.075, 0.16)
    }

    /** The [k]th quarter of beat [n]. */
    private fun late(n: Int, k: Int) = n + k / 4.0 + if (k % 2 == 1) SWING else 0.0

    fun piano(beat: Double, step: Int, seconds: Double, bright: Double, volume: Double) = play(beat, volume, "piano $step $seconds $bright") {
        val turn = 2 * PI * hz(step)
        sound(seconds, 0.003, 0.03) { t ->
            val chime = if (hz(step) * 7 < 9000) 0.12 * exp(-t / 0.05) * sin(turn * 7 * t) else 0.0
            (sin(turn * t + bright * exp(-t / 0.25) * sin(turn * t)) + chime) * exp(-t / 0.5)
        }
    }

    fun chord(beat: Double, chord: IntArray, volume: Double, seconds: Double) {
        for (step in chord) piano(beat, step % 12 + if (step % 12 < 7) 12 else 0, seconds, 1.5, volume)
    }

    /** Has strong overtones, because small speakers can't play the low note itself. */
    fun bass(beat: Double, step: Int, volume: Double, seconds: Double = 0.24) = play(beat, volume, "bass $step $seconds") {
        val turn = 2 * PI * hz(step)
        val slow = maxOf(1.0, seconds / 0.4)
        sound(seconds, 0.0015, 0.01) { t ->
            sin(turn * t) * exp(-t / 0.16 / slow) + 0.6 * sin(2 * turn * t) * exp(-t / 0.12 / slow) +
                0.4 * sin(3 * turn * t) * exp(-t / 0.07) + 0.25 * sin(4 * turn * t) * exp(-t / 0.045) + 0.12 * sin(6 * turn * t) * exp(-t / 0.02)
        }
    }

    /** A choppy keyboard. [open] from 0 to 3 moves which overtones stand out, like a foot on a pedal. */
    private fun wah(beat: Double, step: Int, volume: Double, open: Int) = play(beat, volume, "wah $step $open") {
        val hz = hz(step)
        sound(0.13, 0.0015, 0.012) { t ->
            val center = 700 + 1100 * WAH[open] + 900 * exp(-t / 0.05)
            var sum = 0.0
            for (k in 1..13) if (hz * k < 6500) {
                val away = (hz * k - center) / 700
                sum += sin(2 * PI * hz * k * t) * k.toDouble().pow(-0.6) * exp(-away * away)
            }
            sum * exp(-t / 0.07)
        }
    }

    fun kick(beat: Double, volume: Double) = play(beat, volume, "kick") {
        sound(0.2, 0.001, 0.008) { t -> sin(2 * PI * (47 * t + 2.8 * (1 - exp(-t / 0.03)))) * exp(-t / 0.08) }
    }

    private fun snare(beat: Double, volume: Double) = play(beat, volume, "snare") {
        val hiss = hiss(0.13, bright = false)
        sound(0.13, 0.001, 0.008) { t ->
            0.8 * hiss[(t * SAMPLE_RATE).toInt()] * exp(-t / 0.04) + 0.5 * sin(2 * PI * 190 * t) * exp(-t / 0.03)
        }
    }

    private fun hat(beat: Double, volume: Double, open: Boolean = false) = play(beat, volume, "hat $open") {
        val seconds = if (open) 0.12 else 0.04
        val hiss = hiss(seconds, bright = true)
        sound(seconds, 0.001, 0.008) { t -> hiss[(t * SAMPLE_RATE).toInt()] * exp(-t / if (open) 0.045 else 0.012) }
    }

    /** Noise up to 1 loud: only the high part if [bright], or else the middle. */
    private fun hiss(seconds: Double, bright: Boolean): FloatArray {
        val random = Random(3)
        val noise = FloatArray((seconds * SAMPLE_RATE).toInt() + 3) { random.nextFloat() * 2 - 1 }
        val hiss = FloatArray(noise.size - 2) {
            if (bright) noise[it] - 2 * noise[it + 1] + noise[it + 2] else noise[it] + noise[it + 1] * 0.4f - noise[it + 2] * 0.9f
        }
        val top = hiss.maxOf { abs(it) }
        return FloatArray(hiss.size) { hiss[it] / top }
    }

    private fun hz(step: Int) = 440 * 2.0.pow((root + step - 69) / 12.0)

    /** [wave] gives the sound at a time in seconds. It fades in and out quickly, so that nothing clicks. */
    private inline fun sound(seconds: Double, fadeIn: Double, fadeOut: Double, wave: (Double) -> Double) =
        FloatArray((seconds * SAMPLE_RATE).toInt()) {
            val t = it.toDouble() / SAMPLE_RATE
            (wave(t) * minOf(1.0, t / fadeIn, (seconds - t) / fadeOut)).toFloat()
        }

    private fun play(beat: Double, volume: Double, key: String, make: () -> FloatArray) {
        val sound = sounds.getOrPut(key, make)
        val start = (beat * perBeat).toInt()
        val loud = volume.toFloat()
        for (i in 0 until minOf(sound.size, out.size - start)) out[start + i] += sound[i] * loud
    }

    /** Evens out the volume between songs, and rounds off peaks instead of cutting them. */
    fun record(): ShortArray {
        var power = 0.0
        for (value in out) power += value * value
        val gain = LOUDNESS / sqrt(power / out.size)
        return ShortArray(out.size) { (tanh(out[it] * gain) * 30000).toInt().toShort() }
    }

    private companion object {
        val WAHS = listOf(intArrayOf(2), intArrayOf(0, 3), intArrayOf(2), intArrayOf(1, 2))
        val CHOPS = listOf(intArrayOf(2), intArrayOf(1, 2), intArrayOf(3), intArrayOf(2))
        val WAH = doubleArrayOf(0.5, 1.0, 0.5, 0.0)
    }
}
