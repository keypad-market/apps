package io.github.djmcc34.puzzlebox

import android.R.id.text1
import android.R.id.text2
import android.R.layout.simple_list_item_2
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.widget.ListView
import android.widget.SimpleAdapter

class MainActivity : Activity() {
    private lateinit var list: ListView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = ListView(this)
        val rows = Puzzle.entries.map { mapOf("title" to getString(it.title), "goal" to getString(it.goal)) } +
            mapOf("title" to getString(R.string.about), "goal" to getString(R.string.about_goal))
        list.adapter = SimpleAdapter(this, rows, simple_list_item_2, arrayOf("title", "goal"), intArrayOf(text1, text2))
        list.setOnItemClickListener { _, _, at, _ ->
            if (at < Puzzle.entries.size) startActivity(Intent(this, GameActivity::class.java).putExtra("puzzle", at)) else about()
        }
        setContentView(list)
        list.requestFocus()
        hideSoftKeyBar(this)
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_SOFT_LEFT || code == KeyEvent.KEYCODE_SOFT_RIGHT || code == KeyEvent.KEYCODE_MENU) {
            if (event.repeatCount == 0) about()
            return true
        }
        return super.onKeyDown(code, event)
    }

    private fun about() {
        val license = assets.open("LICENCE.txt").bufferedReader().use { it.readText() }
        AlertDialog.Builder(this).setTitle(R.string.about).setMessage(getString(R.string.about_text) + "\n\n" + license)
            .setPositiveButton(R.string.ok, null).show()
    }
}
