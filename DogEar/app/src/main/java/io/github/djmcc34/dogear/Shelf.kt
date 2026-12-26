package io.github.djmcc34.dogear

import java.io.InputStream

private const val FORMAT = "dogear 2"

/**
 * A file that the app keeps, and where you are in it. In a PDF or picture [left] and [top] are points on the page. In a text
 * [page] is the line in [Lines], [left] the first letter of it on the screen, and [top] how far that is into the file, in percent.
 * In a table [page] is the sheet, [top] the row and [left] the column.
 */
class Book(val id: Int, val name: String, val size: Long, val type: String = "pdf") {
    val kind get() = TYPES[type] ?: Kind.TEXT

    /** 0 until it was opened once. */
    var pages = 0
    var page = 0
    var zoom = 1f
    var left = 0f
    var top = 0f
    val bookmarks = sortedSetOf<Int>()
    /** Only when it was chosen in the menu. */
    var encoding = ""
}

/** The kept files, last opened first. */
class Shelf(val books: MutableList<Book> = mutableListOf()) {
    fun nextId() = (books.maxOfOrNull { it.id } ?: 0) + 1

    fun save() = buildString {
        append(FORMAT)
        for (b in books) {
            append('\n')
            append(listOf(
                b.id, b.size, b.pages, b.page, b.zoom, b.left.orZero(), b.top.orZero(), b.bookmarks.joinToString(","), b.type, b.encoding,
                b.name.replace(Regex("\\s+"), " "),
            ).joinToString("\t"))
        }
    }

    companion object {
        /** Null when it isn't a saved shelf. A damaged line is left out; its file is found again by [Books]. */
        fun load(saved: String): Shelf? {
            val lines = saved.lines()
            if (lines.first() != FORMAT && lines.first() != "dogear 1") return null
            return Shelf(lines.drop(1).mapNotNull(::book).distinctBy { it.id }.toMutableList())
        }

        private fun book(line: String): Book? {
            val parts = line.split('\t')
            val type = when (parts.size) {
                9 -> "pdf" // the first version knew nothing else
                11 -> parts[8].takeIf { it in TYPES } ?: return null
                else -> return null
            }
            return Book(parts[0].toIntOrNull() ?: return null, parts.last(), parts[1].toLongOrNull() ?: return null, type).apply {
                pages = parts[2].toIntOrNull()?.coerceAtLeast(0) ?: 0
                page = parts[3].toIntOrNull()?.coerceAtLeast(0) ?: 0
                zoom = parts[4].toFloatOrNull()?.takeIf { it in ZOOMS } ?: 1f
                left = parts[5].toFloatOrNull().orZero()
                top = parts[6].toFloatOrNull().orZero()
                if (parts.size == 11) encoding = parts[9].takeIf { it in ENCODINGS }.orEmpty()
                parts[7].split(',').mapNotNullTo(bookmarks) { it.toIntOrNull() }
            }
        }

        /** While a page is still being opened, the place on it can be "the very end". */
        private fun Float?.orZero() = if (this == null || !isFinite()) 0f else this
    }
}

/** Reads until [into] is full or the stream ends, and tells how much it was. */
fun InputStream.fill(into: ByteArray): Int {
    var n = 0
    while (n < into.size) {
        val more = read(into, n, into.size - n)
        if (more < 0) break
        n += more
    }
    return n
}

/** Whether both streams hold the same bytes. */
fun same(a: InputStream, b: InputStream, stopped: () -> Boolean = { false }): Boolean {
    val (x, y) = ByteArray(1 shl 16) to ByteArray(1 shl 16)
    while (!stopped()) {
        val n = a.fill(x)
        if (n != b.fill(y)) return false
        if (n == 0) return true
        if (!x.contentEquals(y)) return false
    }
    return false
}
