package io.github.djmcc34.freedoom

import android.media.MediaPlayer
import java.io.IOException

/** Called from the engine to play its songs, which it writes out as MIDI files. */
object Music {
    private var player: MediaPlayer? = null
    private var volume = 1f
    private var held = false
    private var away = false

    @JvmStatic
    @Synchronized
    fun play(path: String, looping: Int) {
        stop(0)
        held = false
        val next = MediaPlayer()
        try {
            next.setDataSource(path)
            next.isLooping = looping != 0
            next.prepare()
        } catch (_: IOException) {
            // A song that can't be played is no reason to stop the game.
            next.release()
            return
        }
        next.setVolume(volume, volume)
        player = next
        update()
    }

    @JvmStatic
    @Synchronized
    fun stop(@Suppress("UNUSED_PARAMETER") unused: Int) {
        player?.release()
        player = null
    }

    @JvmStatic
    @Synchronized
    fun volume(value: Int) {
        volume = value / 127f
        player?.setVolume(volume, volume)
    }

    @JvmStatic
    @Synchronized
    fun hold(on: Int) {
        held = on != 0
        update()
    }

    /** For when the app itself is paused, whatever the game wants. */
    @Synchronized
    fun away(on: Boolean) {
        away = on
        update()
    }

    private fun update() {
        val player = player ?: return
        if (held || away) player.pause() else player.start()
    }
}
