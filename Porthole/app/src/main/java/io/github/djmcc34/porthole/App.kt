package io.github.djmcc34.porthole

import android.app.Application

class App : Application() {
    /** Read when the first page asks for something, off the main thread. */
    val ads by lazy { assets.open("ads.txt").bufferedReader().useLines(Ads::parse) }

    override fun onCreate() {
        super.onCreate()
        // In case the app was killed before it could clean up.
        Clean.atStart(this, Store(this).sites)
    }
}
