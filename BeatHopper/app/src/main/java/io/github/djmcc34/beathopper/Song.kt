package io.github.djmcc34.beathopper

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

const val SAMPLE_RATE = 22050

/** Extra beats of music after the finish, to fade out. */
private const val TAIL = 4

/** Chords as steps up from the root, one per four beats, and the scale the melody uses. */
private val PROGRESSIONS = arrayOf(intArrayOf(0, 5, 3, 7), intArrayOf(0, 8, 3, 10), intArrayOf(0, 3, 8, 7))
private val MELODY = intArrayOf(12, 15, 19, 22, 24, 19, 27, 22)

/** Original music made from the level itself: a lead note sounds wherever the cube should take off or flip. */
fun compose(level: Level): ShortArray {
    val perBeat = framesPerBeat(level)
    val out = FloatArray(((level.beats.length + TAIL) * perBeat).toInt())
    val chords = PROGRESSIONS[level.root % PROGRESSIONS.size]
    var noise = 1234567
    var note = 0

    fun hz(step: Int) = 440.0 * 2.0.pow((level.root + step - 69) / 12.0)

    fun tone(beat: Double, beats: Double, step: Int, volume: Float, square: Boolean) {
        val start = (beat * perBeat).toInt()
        val count = (beats * perBeat).toInt()
        val turn = (hz(step) / SAMPLE_RATE).toFloat()
        var phase = 0f
        for (i in 0 until minOf(count, out.size - start)) {
            phase += turn
            if (phase >= 1f) phase -= 1f
            val wave = if (square) (if (phase < 0.3f) 1f else -0.43f) else (if (phase < 0.5f) phase * 4 - 1 else 3 - phase * 4)
            val left = 1f - i.toFloat() / count
            out[start + i] += wave * volume * left * minOf(1f, i / 60f)
        }
    }

    fun drum(beat: Double, seconds: Float, volume: Float, kick: Boolean) {
        val start = (beat * perBeat).toInt()
        val count = (seconds * SAMPLE_RATE).toInt()
        var phase = 0.0
        for (i in 0 until minOf(count, out.size - start)) {
            val left = 1f - i.toFloat() / count
            val wave = if (kick) {
                phase += (45 + 130 * left * left * left) / SAMPLE_RATE
                sin(phase * 2 * PI).toFloat()
            } else {
                noise = noise * 1103515245 + 12345
                (noise shr 16) / 32768f
            }
            out[start + i] += wave * volume * left * left
        }
    }

    for (n in 0 until level.beats.length) {
        val chord = chords[n / 4 % 4]
        // Each section adds a layer, so the song builds.
        val section = n / SECTION
        // Every fourth section drops the bass for a high, thin tune.
        val calm = section % 4 == 3
        drum(n.toDouble(), 0.16f, 0.55f, kick = true)
        if (n % 2 == 1) drum(n.toDouble(), 0.13f, 0.22f, kick = false)
        drum(n + 0.5, 0.04f, 0.13f, kick = false)
        if (!calm) {
            tone(n.toDouble(), 0.45, chord - 12, 0.26f, square = false)
            tone(n + 0.5, 0.4, chord, 0.2f, square = false)
        }
        if (section > 0) for (k in 0 until 4) {
            tone(n + k / 4.0, 0.2, chord + intArrayOf(12, 19, 24, 19)[k] + (if (calm) 12 else 0), 0.05f, square = true)
        }
        for (late in level.notesAt(n)) {
            tone(n + late, 0.8, chord % 12 + MELODY[note % MELODY.size], 0.17f, square = true)
            note++
        }
    }
    tone(level.beats.length.toDouble(), 3.5, 0, 0.25f, square = false)
    tone(level.beats.length.toDouble(), 3.5, 12, 0.12f, square = true)
    tone(level.beats.length.toDouble(), 3.5, 19, 0.1f, square = true)
    return ShortArray(out.size) { (out[it].coerceIn(-1f, 1f) * 30000).toInt().toShort() }
}

fun framesPerBeat(level: Level): Double = SAMPLE_RATE * 60.0 / level.bpm
