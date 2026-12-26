package io.github.djmcc34.translate

import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.Formatter
import android.view.KeyEvent
import io.github.djmcc34.shared.Row
import io.github.djmcc34.shared.RowsView
import io.github.djmcc34.shared.choose

/** All languages, those on the phone first. */
class LanguagesView(private val app: MainActivity) : RowsView(app) {
    private var here = emptySet<Language>()
    private var begun = emptySet<Language>()
    private var lines = emptyList<Language>()

    override val title get() = app.getString(R.string.languages)
    override val info get() = app.getString(R.string.free, size(app.folder.usableSpace))
    override val okHint get() = app.getString(if (lines[selected] in here) R.string.ok_use else R.string.ok_download)
    override val count get() = lines.size

    init { load() }

    private fun size(bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    fun load() {
        val chosen = lines.getOrNull(selected)
        here = installed(app.languages, app.folder).toSet()
        begun = app.languages.filter { it !in here && onDisk(it, app.folder) > 0 }.toSet()
        lines = app.languages.sortedByDescending { it in here } // keeps the order of the names
        selected = lines.indexOf(chosen).coerceAtLeast(0)
        invalidate()
    }

    override fun row(i: Int): Row {
        val l = lines[i]
        return if (l in here) Row(l.name, app.getString(R.string.on_phone, size(l.size)), if (l == app.language) app.getString(R.string.in_use) else "")
        else Row(l.name, app.getString(if (l in begun) R.string.unfinished else R.string.to_download, size(l.download)), app.getString(R.string.get))
    }

    override fun open() = lines[selected].let { if (it in here) app.use(it) else app.get(it) }
    override fun back() = app.closeList()

    override fun press(keyCode: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_POUND) return false
        if (lines[selected] in here + begun) app.askDelete(lines[selected])
        return true
    }

    override fun showMenu() = choose(context, null, buildList {
        val l = lines[selected]
        if (l in here + begun) add(app.getString(R.string.delete_it, l.name) to { app.askDelete(l) })
        add(app.getString(R.string.help) to app::help)
    })
}

/** The history, or only the favorites. */
class SavedView(private val app: MainActivity, private val favorites: Boolean) : RowsView(app) {
    private val lines get() = if (favorites) app.shelf.favorites else app.shelf.all
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    override val title get() = app.getString(if (favorites) R.string.favorites else R.string.history)
    override val info get() = "$count"
    override val okHint get() = app.getString(if (count == 0) R.string.nothing else R.string.ok_open)
    override val count get() = lines.size
    override val empty get() = app.getString(if (favorites) R.string.no_favorites else R.string.no_history)

    override fun row(i: Int): Row {
        val s = lines[i]
        // The sizes are those of RowsView. It cuts names in the middle, and lets the second line run into the tag.
        return Row(cut(s.source, 0.052f, 0.92f), cut(s.result, 0.043f, 0.7f), s.code.take(2).uppercase() + if (s.favorite) " ★" else "")
    }

    private fun cut(text: String, size: Float, room: Float): String {
        paint.textSize = height * size
        return TextUtils.ellipsize(text.replace('\n', ' '), paint, width * room, TextUtils.TruncateAt.END).toString()
    }

    override fun open() { lines.getOrNull(selected)?.let(app::show) }
    override fun back() = app.closeList()

    private fun delete() { lines.getOrNull(selected)?.let(app::askRemove) }

    override fun press(keyCode: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_POUND) return false
        delete()
        return true
    }

    override fun showMenu() = choose(context, null, buildList {
        lines.getOrNull(selected)?.let { s ->
            add(app.getString(if (s.favorite) R.string.unfavorite else R.string.favorite) to { app.toggle(s); invalidate() })
            add(app.getString(R.string.delete) to ::delete)
        }
        if (!favorites && lines.any { !it.favorite }) add(app.getString(R.string.clear_history) to app::askClear)
        add(app.getString(R.string.help) to app::help)
    })
}
