package io.github.djmcc34.countdown

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.View
import android.view.WindowInsets

class MainActivity : Activity() {
    private lateinit var view: MainView

    /** The screen always draws the current local date, so redrawing is all a new day needs. */
    private val clock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = view.invalidate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = MainView(this)
        setContentView(view)
        view.requestFocus()

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
    }

    override fun onResume() {
        super.onResume()
        view.invalidate()
        registerReceiver(clock, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
    }

    override fun onPause() {
        unregisterReceiver(clock)
        super.onPause()
    }
}
