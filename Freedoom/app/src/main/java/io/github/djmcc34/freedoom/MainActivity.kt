package io.github.djmcc34.freedoom

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.ArrayAdapter
import android.widget.ListView

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("freedoom", Context.MODE_PRIVATE) }
    private lateinit var list: ListView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = ListView(this)
        list.setOnItemClickListener { _, _, item, _ -> choose(item) }
        setContentView(list)
        list.requestFocus()
        hideSoftKeyBar(this)
    }

    override fun onResume() {
        super.onResume()
        update()
    }

    private fun update() {
        val at = maxOf(0, list.selectedItemPosition)
        list.adapter = ArrayAdapter(
            this, android.R.layout.simple_list_item_1,
            listOf(
                getString(R.string.phase1),
                getString(R.string.phase2),
                getString(if (prefs.getBoolean("sideways", false)) R.string.view_sideways else R.string.view_upright),
                getString(if (prefs.getBoolean("run", true)) R.string.run_on else R.string.run_off),
                getString(R.string.controls),
                getString(R.string.licenses),
            ),
        )
        list.setSelection(at)
    }

    private fun choose(item: Int) {
        when (item) {
            0, 1 -> startActivity(Intent(this, GameActivity::class.java).putExtra("phase", item + 1))
            2 -> toggle("sideways", false)
            3 -> toggle("run", true)
            4 -> show(R.string.controls, getString(R.string.controls_text))
            5 -> chooseLicense()
        }
    }

    private fun toggle(key: String, default: Boolean) {
        prefs.edit().putBoolean(key, !prefs.getBoolean(key, default)).apply()
        update()
    }

    private fun chooseLicense() {
        val files = arrayOf("Freedoom-COPYING.txt", "CREDITS.txt", "CREDITS-MUSIC.txt", "GPL-2.0.txt")
        val names = arrayOf(getString(R.string.about), *files)
        AlertDialog.Builder(this).setItems(names) { _, item ->
            if (item == 0) show(R.string.about, getString(R.string.about_text))
            else show(R.string.licenses, assets.open(files[item - 1]).bufferedReader().use { it.readText() })
        }.show()
    }

    private fun show(title: Int, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton(R.string.ok, null).show()
    }
}

/** TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels. */
fun hideSoftKeyBar(activity: Activity) {
    activity.window.insetsController?.hide(WindowInsets.Type.systemBars())
    val softKeys = activity.resources.getIdentifier("decor_menu_bar", "id", "android")
    activity.window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
}
