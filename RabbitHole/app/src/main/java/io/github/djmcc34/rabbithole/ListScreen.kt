package io.github.djmcc34.rabbithole

import android.view.KeyEvent
import io.github.djmcc34.shared.Row
import io.github.djmcc34.shared.RowsView
import io.github.djmcc34.shared.choose

/** History, saved articles, contents or languages. */
class ListScreen(
    private val app: MainActivity,
    override val title: String,
    override val empty: String,
    start: Int,
    private val rows: () -> List<Row>,
    private val extra: List<Pair<String, () -> Unit>> = emptyList(),
    private val remove: ((Int) -> Unit)? = null,
    private val letters: Boolean = false, // the digits go to the next name with one of their letters
    private val open: (Int) -> Unit,
) : RowsView(app) {
    init { selected = start }

    override val info get() = if (count == 0) "" else "${selected + 1}/$count"
    override val okHint get() = if (count == 0) "" else app.getString(R.string.ok_open)
    override val count get() = rows().size
    override fun row(i: Int) = rows()[i]
    override fun open() { if (selected < count) open(selected) }
    override fun back() = app.back()

    override fun press(keyCode: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_POUND || remove == null) return false
        if (selected < count) remove.invoke(selected)
        return true
    }

    /** Before the list itself, where 2 and 8 go up and down. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!letters || keyCode !in KeyEvent.KEYCODE_2..KeyEvent.KEYCODE_9) return super.onKeyDown(keyCode, event)
        val wanted = listOf("abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz")[keyCode - KeyEvent.KEYCODE_2]
        val names = rows().map { it.name }
        selected = (1..names.size).map { (selected + it) % names.size }.firstOrNull { names[it].first().lowercaseChar() in wanted } ?: selected
        invalidate()
        return true
    }

    override fun showMenu() = choose(context, null, buildList {
        if (count > 0 && remove != null) add(app.getString(R.string.remove) to { remove.invoke(selected) })
        if (count > 0) addAll(extra)
        add(app.getString(R.string.search) to app::search)
        add(app.getString(R.string.help) to app::help)
    })
}
