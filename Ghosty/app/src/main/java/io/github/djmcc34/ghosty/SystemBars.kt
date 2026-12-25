package io.github.djmcc34.ghosty

import android.app.Activity
import android.view.View
import android.view.WindowInsets

/** TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels. */
fun Activity.hideSystemBars() {
    window.insetsController?.hide(WindowInsets.Type.systemBars())
    val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
    window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
}
