package io.github.djmcc34.meditate

import android.content.Context
import android.provider.Settings
import java.time.LocalDate

/** Settings, the running session and the log. Always read from preferences, which the bell also changes. */
class Store(private val context: Context) {
    val prefs = context.getSharedPreferences("meditate", Context.MODE_PRIVATE)!!

    var custom by IntSetting("custom", 30)
    var choice by IntSetting("choice", 1)
    var intervalMinutes by IntSetting("interval", 0)
    var sound by IntSetting("sound", 1)

    /** Null when nothing is running or paused. Times count from boot, so a restart ends the session. */
    var session: Session?
        get() = if (prefs.getInt("boot", -1) != boot()) null
        else prefs.getString("session", null)?.let { Session.load(it) }
        set(value) = prefs.edit().putString("session", value?.save()).putInt("boot", boot()).apply()

    private fun boot() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    val log get() = loadLog(prefs.getString("log", "")!!)

    /** Ends the session and logs it if it lasted a full minute. */
    fun finish(elapsedMs: Long) {
        val minutes = (elapsedMs / 60_000).toInt()
        if (minutes > 0) {
            val sitting = Sitting(LocalDate.now().toEpochDay(), minutes)
            prefs.edit().putString("log", saveLog(log + sitting)).apply()
        }
        session = null
    }

    private inner class IntSetting(private val key: String, private val default: Int) {
        operator fun getValue(owner: Any?, property: Any?) = prefs.getInt(key, default)
        operator fun setValue(owner: Any?, property: Any?, value: Int) = prefs.edit().putInt(key, value).apply()
    }
}
