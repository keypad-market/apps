package io.github.djmcc34.thumbindex

import android.view.KeyEvent
import io.github.djmcc34.shared.Row
import io.github.djmcc34.shared.RowsView
import io.github.djmcc34.shared.choose

/** The history, or the favorites. */
class WordsView(private val app: MainActivity, private val favorites: Boolean) : RowsView(app) {
    private val words get() = if (favorites) app.shelf.favorites else app.shelf.history

    override val title get() = app.getString(if (favorites) R.string.favorites else R.string.history)
    override val info get() = "$count"
    override val okHint get() = app.getString(if (count == 0) R.string.nothing else R.string.ok_open)
    override val count get() = words.size
    override val empty get() = app.getString(if (favorites) R.string.no_favorites else R.string.no_history)

    override fun row(i: Int) = Row(words[i], tag = "")

    override fun open() { words.getOrNull(selected)?.let(app::lookUp) }
    override fun back() = app.closeList()

    private fun askRemove() { words.getOrNull(selected)?.let { app.askRemove(it, favorites) } }

    override fun press(keyCode: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_POUND) return false
        askRemove()
        return true
    }

    override fun showMenu() = choose(context, null, buildList {
        if (count > 0) {
            add(app.getString(R.string.remove) to ::askRemove)
            if (!favorites) add(app.getString(R.string.clear_history) to app::askClear)
        }
        add(app.getString(R.string.search) to app::search)
        add(app.getString(R.string.help) to app::help)
    })
}
