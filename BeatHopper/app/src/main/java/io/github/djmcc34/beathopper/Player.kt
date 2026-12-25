package io.github.djmcc34.beathopper

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack

/** Plays one song and tells how far it has been heard, allowing for the phone's audio delay. */
class Player {
    private var track: AudioTrack? = null
    private val stamp = AudioTimestamp()
    private var startNanos = 0L
    private var startFrame = 0
    private var measured = true

    /** Time from asking for sound to hearing it, measured whenever a song starts from the top. */
    var delayMs = 80
        private set

    fun load(song: ShortArray) {
        release()
        val format = AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        track = AudioTrack.Builder().setAudioFormat(format).setAudioAttributes(attributes)
            .setBufferSizeInBytes(song.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
            .also { it.write(song, 0, song.size) }
    }

    fun playFrom(frame: Int) {
        val track = track ?: return
        track.pause()
        track.playbackHeadPosition = frame.coerceIn(0, track.bufferSizeInFrames - 1)
        startFrame = frame
        measured = frame != 0
        startNanos = System.nanoTime()
        track.play()
    }

    fun pause() {
        track?.pause()
    }

    /** Seconds into the song at [now], or slightly before the start while the sound is on its way. */
    fun heard(now: Long): Double {
        if (!measured && now - startNanos > 500_000_000L) measure()
        return startFrame.toDouble() / SAMPLE_RATE + (now - startNanos) / 1e9 - delayMs / 1000.0
    }

    private fun measure() {
        measured = true
        val track = track ?: return
        if (!track.getTimestamp(stamp) || stamp.framePosition <= 0) return
        val delay = (stamp.nanoTime - startNanos) / 1e6 - stamp.framePosition * 1000.0 / SAMPLE_RATE
        if (delay in 0.0..400.0) nextDelayMs = delay.toInt()
    }

    /** Used from the next start on, so the cube never jumps ahead or back mid-level. */
    private var nextDelayMs = -1

    fun applyMeasuredDelay() {
        if (nextDelayMs >= 0) delayMs = nextDelayMs
    }

    fun release() {
        track?.release()
        track = null
    }
}
