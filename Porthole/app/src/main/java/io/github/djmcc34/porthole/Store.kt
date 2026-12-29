package io.github.djmcc34.porthole

import android.content.Context

/** Everything Porthole itself keeps: bookmarks, the sites to stay signed in to, and the PIN check. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("porthole", Context.MODE_PRIVATE)

    var bookmarks: List<Bookmark>
        get() = Bookmarks.read(prefs.getString("bookmarks", "").orEmpty())
        set(value) = prefs.edit().putString("bookmarks", Bookmarks.write(value)).apply()

    var sites: Set<String>
        get() = prefs.getStringSet("sites", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("sites", value).apply()

    var pin: String?
        get() = prefs.getString("pin", null)
        set(value) = prefs.edit().putString("pin", value).apply()

    var wrongPins: Int
        get() = prefs.getInt("wrong", 0)
        set(value) = prefs.edit().putInt("wrong", value).apply()

    var waitUntil: Long
        get() = prefs.getLong("wait", 0)
        set(value) = prefs.edit().putLong("wait", value).apply()
}
