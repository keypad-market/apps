package io.github.djmcc34.freedoom

import android.view.Surface

/** The C engine. It can only start once per process, so the game has a process of its own. */
object Engine {
    init {
        System.loadLibrary("freedoom")
    }

    external fun start(folder: String, args: Array<String>)
    external fun surface(surface: Surface?)
    external fun layout(sideways: Boolean, alwaysRun: Boolean)
    external fun key(code: Int, down: Boolean)
    external fun pause(paused: Boolean)

    /** Fills in health, armor, ammo or -1, keys, weapon, in a level, episode, map, frames, level tics, menu open, map open. */
    external fun stats(into: IntArray)
}
