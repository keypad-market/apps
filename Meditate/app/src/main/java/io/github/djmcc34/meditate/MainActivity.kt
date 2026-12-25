package io.github.djmcc34.meditate

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.WindowInsets

class MainActivity : Activity() {
    private lateinit var timerView: TimerView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        timerView = TimerView(this)
        setContentView(timerView)
        timerView.requestFocus()

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
    }

    override fun onResume() {
        super.onResume()
        timerView.resume()
    }

    override fun onPause() {
        timerView.pause()
        super.onPause()
    }
}
