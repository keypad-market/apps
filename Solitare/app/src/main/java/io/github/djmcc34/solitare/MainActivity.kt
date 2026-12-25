package io.github.djmcc34.solitare

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.WindowInsets

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("game", MODE_PRIVATE) }
    private lateinit var view: GameView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = GameView(this, Game.load(prefs.getString("save", null)) ?: Game(), ::save)
        setContentView(view)
        view.requestFocus()
        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
    }

    override fun onPause() {
        super.onPause()
        view.stopCascade()
        save()
    }

    private fun save() = prefs.edit().putString("save", view.game.save()).apply()
}
