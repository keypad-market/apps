package io.github.djmcc34.ziptie

import android.content.Context
import android.text.format.Formatter
import android.view.KeyEvent
import io.github.djmcc34.shared.Row
import io.github.djmcc34.shared.RowsView
import io.github.djmcc34.shared.choose
import java.io.File
import java.io.IOException

/** An archive that is being looked at. */
class Opened(val file: File, val archive: Archive, val contents: Contents) {
    /** A folder with the archive's name next to it. One packed file needs no folder. */
    val target: File get() = if (archive is GzArchive) file.parentFile!! else File(file.parentFile, baseName(file.name))
}

/** The folders of the phone, and those in an archive. */
class BrowserView(context: Context, private val app: MainActivity, private val root: File) : RowsView(context) {
    /** Either [file] or [node] is there. */
    class Line(val name: String, val isFolder: Boolean, val size: Long, val files: Int, val file: File?, val node: Node?)

    var folder = root
        private set
    var opened: Opened? = null
        private set
    private var inside = ""
    private var lines = emptyList<Line>()
    private val marks = HashSet<Line>()
    private var space = 0L
    private var ready = false

    override val title
        get() = opened?.let { inside.substringAfterLast('/').ifEmpty { it.file.name } } ?: if (folder == root) context.getString(R.string.storage) else folder.name
    override val info: String
        get() = when {
            marks.isNotEmpty() -> context.getString(R.string.selected, marks.size)
            !ready -> ""
            opened != null -> size(opened!!.contents.items.sumOf { maxOf(0, it.size) })
            else -> context.getString(R.string.free, size(space))
        }
    override val okHint: String
        get() = context.getString(if (!app.allowed) R.string.ok_allow else if (lines.isEmpty()) R.string.nothing else R.string.ok_open)
    override val count get() = lines.size
    override val empty: String get() = context.getString(if (!app.allowed) R.string.not_allowed else if (ready) R.string.empty else R.string.nothing)

    /** What the menu is about: the marked lines, or else the chosen one. */
    val chosen get() = if (marks.isEmpty()) listOfNotNull(lines.getOrNull(selected)) else lines.filter { it in marks }

    fun size(bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    /** Shows [to], with the line [select] chosen. */
    fun go(to: File = folder, select: String? = null) {
        app.work(R.string.reading, { _, _ ->
            val found = to.listFiles() ?: throw IOException(to.path)
            found.map {
                val isFolder = it.isDirectory
                Line(it.name, isFolder, if (isFolder) 0 else it.length(), if (isFolder) it.list()?.size ?: 0 else 0, it, null)
            } to to.usableSpace
        }) { (found, free) ->
            folder = to
            space = free
            opened = null
            show(found, select)
        }
    }

    fun enter(archive: Opened) {
        opened = archive
        goInside("", null)
    }

    private fun goInside(to: String, select: String?) {
        inside = to
        show(nodes(opened!!.contents.items, to).map { Line(it.name, it.isFolder, it.size, it.files, null, it) }, select)
    }

    private fun show(found: List<Line>, select: String?) {
        lines = found.sortedWith(compareBy(BY_NAME) { it.isFolder to it.name })
        marks.clear()
        ready = true
        selected = lines.indexOfFirst { it.name == select }.coerceAtLeast(0)
        invalidate()
    }

    override fun row(i: Int): Row {
        val line = lines[i]
        val below = when {
            line.isFolder && line.node != null -> resources.getQuantityString(R.plurals.folder_files, line.files, line.files, size(line.size))
            line.isFolder -> resources.getQuantityString(R.plurals.folder_items, line.files, line.files)
            line.size < 0 -> context.getString(R.string.unknown_size)
            line.node?.item?.locked == true -> context.getString(R.string.locked_size, size(line.size))
            else -> size(line.size)
        }
        return Row(line.name, below, if (line.isFolder) "" else ending(line.name).take(6).uppercase(), if (marks.isEmpty()) null else line in marks)
    }

    override fun open() {
        if (!app.allowed) return app.ask()
        val line = lines.getOrNull(selected) ?: return
        when {
            line.isFolder && line.file != null -> go(line.file)
            line.isFolder -> goInside(line.node!!.path, null)
            line.file == null -> app.openItem(line.node!!.item!!)
            isArchiveName(line.name) -> app.openArchive(line.file)
            else -> app.openFile(line.file)
        }
    }

    override fun back() {
        val archive = opened
        when {
            archive != null && inside.isNotEmpty() -> goInside(inside.substringBeforeLast('/', ""), inside.substringAfterLast('/'))
            archive != null -> go(select = archive.file.name)
            folder != root && app.allowed -> go(folder.parentFile!!, folder.name)
            else -> app.finish()
        }
    }

    override fun press(keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_STAR -> lines.getOrNull(selected)?.let {
                if (!marks.remove(it)) marks += it
                if (selected < count - 1) selected++
            }
            KeyEvent.KEYCODE_POUND -> markAll()
            else -> return false
        }
        return true
    }

    private fun markAll() {
        if (marks.size == lines.size) marks.clear() else marks += lines
        invalidate()
    }

    override fun showMenu() {
        val chosen = chosen
        val one = chosen.singleOrNull()
        val archive = opened
        fun s(id: Int) = context.getString(id)
        choose(context, one?.name ?: if (chosen.isEmpty()) null else context.getString(R.string.selected, chosen.size), buildList {
            if (chosen.isNotEmpty() && archive != null) {
                val items = itemsOf(archive.contents.items, chosen.map { it.node!! })
                add((if (one == null) context.getString(R.string.extract_selected, chosen.size) else s(R.string.extract)) to { app.extract(archive, items) })
                add(s(R.string.extract_all) to { app.extract(archive, archive.contents.items) })
                if (one?.isFolder == false) add(s(R.string.open_in) to { app.openItem(one.node!!.item!!) })
            } else if (chosen.isNotEmpty()) {
                val files = chosen.map { it.file!! }
                if (one?.isFolder == false && isArchiveName(one.name)) add(s(R.string.extract_all) to { app.openArchive(files[0], true) })
                add(s(R.string.compress) to { app.compress(folder, files) })
                // Android and its apps count on these folders.
                if (folder != root || files.none { it.name in KEPT }) {
                    if (one != null) add(s(R.string.rename) to { app.rename(files[0]) })
                    add(s(R.string.delete) to { app.delete(files) })
                }
            }
            if (chosen.isNotEmpty()) {
                add((if (marks.size == lines.size) s(R.string.select_none) else s(R.string.select_all)) to ::markAll)
                add(s(R.string.properties) to { app.properties(chosen, archive) })
            }
            add(s(R.string.licenses) to app::licenses)
            add(s(R.string.help) to app::help)
        })
    }

    private companion object {
        val KEPT = setOf("Android", "Alarms", "Audiobooks", "DCIM", "Documents", "Download", "Movies", "Music", "Notifications", "Pictures", "Podcasts", "Ringtones")
    }
}
