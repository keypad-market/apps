package io.github.djmcc34.tinypoet

import android.view.KeyEvent
import io.github.djmcc34.shared.Row
import io.github.djmcc34.shared.RowsView
import io.github.djmcc34.shared.choose

/** The saved poems, the newest first. */
class SavedView(private val app: MainActivity) : RowsView(app) {
    override val title get() = app.getString(R.string.saved)
    override val info get() = app.poems.size.toString()
    override val okHint get() = if (count == 0) "" else app.getString(R.string.ok_read)
    override val count get() = app.poems.size
    override val empty get() = app.getString(R.string.none_saved)

    override fun row(i: Int) = app.poems[i].let { Row(it.title, it.text.lineSequence().first()) }
    override fun open() { if (count > 0) app.read(app.poems[selected]) }
    override fun back() = app.closeList()

    override fun press(keyCode: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_POUND) return false
        if (count > 0) app.askDelete(app.poems[selected])
        return true
    }

    override fun showMenu() = choose(context, null, buildList {
        if (count > 0) add(app.getString(R.string.delete) to { app.askDelete(app.poems[selected]) })
        add(app.getString(R.string.help) to app::help)
    })
}
