package io.github.djmcc34.dogear

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

private const val SPARE = 50L shl 20

class NoSpace(val size: Long) : Exception()

/** The files that the app keeps for itself, and the list of them. */
class Books(private val context: Context) {
    private val dir = File(context.filesDir, "books").apply { mkdirs() }
    private val index = AtomicFile(File(context.filesDir, "shelf.txt"))
    val shelf = load()
    private var lastId = shelf.nextId() - 1

    fun file(book: Book) = File(dir, "${book.id}.${book.type}")

    /** What [Word] or [Excel] made of a file. It is made again when Android has cleared it away; a change in its lines needs a new name. */
    fun converted(book: Book, sheet: Int = 0) = File(context.cacheDir, "${book.id}." + if (book.kind == Kind.TABLE) "$sheet.table1" else "word1")

    private fun forget(book: Book) = context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("${book.id}.") }.forEach(File::delete)

    private fun load(): Shelf {
        val saved = try {
            index.openRead().use { it.readBytes().decodeToString() }
        } catch (_: FileNotFoundException) {
            null
        }
        val shelf = saved?.let(Shelf::load) ?: Shelf()
        val files = dir.listFiles().orEmpty()
        files.filter { it.extension == "part" }.forEach(File::delete) // a copy that was interrupted
        context.cacheDir.listFiles().orEmpty().filter { it.extension == "part" }.forEach(File::delete)
        shelf.books.removeAll { !file(it).exists() }
        // A file that the list doesn't know, because the list was lost.
        for (f in files.filter { it.extension in TYPES }) {
            val id = f.nameWithoutExtension.toIntOrNull() ?: continue
            if (shelf.books.none { it.id == id }) shelf.books += Book(id, context.getString(R.string.recovered, id), f.length(), f.extension)
        }
        return shelf
    }

    /** False when the phone is full, for example. The list from before is kept then. */
    fun save(): Boolean {
        val out = try {
            index.startWrite()
        } catch (_: IOException) {
            return false
        }
        return try {
            out.write(shelf.save().toByteArray())
            index.finishWrite(out)
            true
        } catch (_: IOException) {
            index.failWrite(out)
            false
        }
    }

    fun remove(book: Book) {
        shelf.books.remove(book)
        save()
        file(book).delete()
        forget(book)
    }

    /**
     * Copies a file from another app, as Android lets us read it only once. Runs in the background; [known] are the files the app
     * has already. The result is one of those when it is the same file, a new one that isn't on the shelf yet, or null when stopped.
     */
    fun copy(uri: Uri, name: String, ending: String, size: Long, known: List<Book>, stopped: () -> Boolean, progress: (Long) -> Unit): Book? {
        fun open() = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
        val start = ByteArray(4096).let { bytes -> bytes.copyOf(open().use { it.fill(bytes) }) }
        val type = typeOf(start, ending)
        for (b in known) if (b.size == size && b.name == name && b.type == type) {
            if (open().use { new -> file(b).inputStream().use { same(new, it, stopped) } }) return b
        }
        if (stopped()) return null
        if (size > dir.usableSpace - SPARE) throw NoSpace(size)
        val part = File.createTempFile("copy", ".part", dir)
        try {
            var done = 0L
            open().use { from ->
                part.outputStream().use { to ->
                    val buffer = ByteArray(1 shl 17)
                    while (true) {
                        if (stopped()) return null
                        val n = from.read(buffer)
                        if (n < 0) break
                        to.write(buffer, 0, n)
                        done += n
                        progress(done)
                    }
                    to.fd.sync()
                }
            }
            val book = Book(synchronized(this) { ++lastId }, name, done, type)
            forget(book)
            if (!part.renameTo(file(book))) throw IOException()
            return book
        } finally {
            part.delete()
        }
    }
}
