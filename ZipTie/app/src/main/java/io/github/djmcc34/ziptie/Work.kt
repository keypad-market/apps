package io.github.djmcc34.ziptie

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.BitSet
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** So much always stays free: a full phone stops working properly. */
const val RESERVE = 500L shl 20

/** What to do with files that are already there. */
enum class Existing { KEEP_BOTH, SKIP, REPLACE }

/** How far the work is. [ofBytes] is 0 when nobody knows. */
class Progress(val name: String, val files: Int, val ofFiles: Int, val bytes: Long, val ofBytes: Long)

/** [trouble] is what ended it early. */
class Report {
    var done = 0
    var skipped = 0
    val failed = ArrayList<Pair<String, Why>>()
    var trouble: Trouble? = null
}

private const val PARTLY = ".ziptie-unpacking"

/** The files of [items] that are already in [folder]. */
fun existing(items: List<Item>, folder: File): Set<File> =
    items.filter { it.kind == Kind.FILE }.mapNotNullTo(LinkedHashSet()) { place(folder, it.path!!).takeIf(File::exists) }

/**
 * Unpacks [items] into [folder], at most [room] bytes. Each file gets its name only once it is complete. Only the files in
 * [known], which the user was asked about, are ever replaced.
 */
fun extract(
    archive: Archive, items: List<Item>, folder: File, known: Set<File>, how: Existing, room: Long,
    stopped: () -> Boolean = { false }, progress: (Progress) -> Unit = {},
): Report {
    val report = Report()
    val files = items.filter { it.kind == Kind.FILE && !it.locked }
    val total = files.sumOf { maxOf(0, it.size) }
    if (files.any { it.size > room } || total < 0 || total > room) throw Trouble(Why.NO_SPACE)
    val wanted = BitSet()
    items.forEach { if (!it.locked) wanted.set(it.index) }
    val old = known.mapTo(HashSet()) { it.path.lowercase() } // A.txt and a.txt are the same file on the phone
    val ready = HashSet<File>()
    var bytes = 0L
    var seen = 0

    fun ready(at: File): Boolean = at in ready || ((at.isDirectory || at.mkdirs()) && ready.add(at))

    fun write(item: Item, from: InputStream) {
        val to = place(folder, item.path!!)
        progress(Progress(item.path, ++seen, files.size, bytes, total))
        val replace = to.path.lowercase() in old && how == Existing.REPLACE && to.isFile
        if (to.path.lowercase() in old && how == Existing.SKIP) {
            report.skipped++
            return
        }
        if (!ready(to.parentFile!!)) throw IOException("No folder")
        val partly = File(to.parentFile, PARTLY)
        var size = 0L
        try {
            FileOutputStream(partly).use { out ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    if (stopped()) throw Trouble(Why.STOPPED)
                    val n = from.read(buffer)
                    if (n < 0) break
                    size += n
                    bytes += n
                    if (item.sure && size > item.size) throw Trouble(Why.DAMAGED)
                    if (bytes > room) throw Trouble(Why.NO_SPACE)
                    out.write(buffer, 0, n)
                    progress(Progress(item.path, seen, files.size, bytes, total))
                }
            }
            // The same name twice in one archive also comes here.
            if (!partly.renameTo(if (replace) to else free(to))) throw IOException("No name")
            old.remove(to.path.lowercase())
            report.done++
        } finally {
            partly.delete()
        }
    }

    try {
        if (!ready(folder)) throw IOException("No folder")
        archive.walk(wanted, stopped) { item, from ->
            if (!wanted[item.index] || item.path == null) return@walk
            if (item.kind == Kind.FOLDER) ready(place(folder, item.path))
            if (item.kind != Kind.FILE) return@walk
            try {
                write(item, from)
            } catch (e: Trouble) {
                if (e.why == Why.STOPPED || e.why == Why.NO_SPACE) throw e
                report.failed += item.path to e.why
            } catch (e: IOException) {
                if (folder.usableSpace < 1 shl 20) throw Trouble(Why.NO_SPACE)
                report.failed += item.path to Why.DAMAGED
            }
        }
    } catch (e: Trouble) {
        report.trouble = e
    }
    return report
}

/** Everything in [files] and the folders below, without following links. */
fun tree(files: List<File>, stopped: () -> Boolean = { false }): List<File> {
    val all = ArrayList<File>()
    val left = ArrayDeque(files)
    while (left.isNotEmpty()) {
        if (stopped()) throw Trouble(Why.STOPPED)
        val file = left.removeFirst()
        all += file
        if (file.isDirectory && !Files.isSymbolicLink(file.toPath())) left += file.listFiles() ?: throw IOException(file.name)
    }
    return all
}

/** Makes the zip [to] of [sources], which are all in the same folder. It gets its name only once it is complete. */
fun compress(sources: List<File>, to: File, room: Long, stopped: () -> Boolean = { false }, progress: (Progress) -> Unit = {}) {
    val all = tree(sources, stopped).filter { !Files.isSymbolicLink(it.toPath()) }
    if (all.size > MAX_FILES) throw Trouble(Why.TOO_MANY)
    val total = all.sumOf { if (it.isFile) it.length() else 0 }
    val files = all.count { it.isFile }
    val partly = File(to.parentFile, PARTLY)
    try {
        val out = FileOutputStream(partly)
        ZipOutputStream(BufferedOutputStream(out, 1 shl 16)).use { zip ->
            val buffer = ByteArray(1 shl 16)
            var bytes = 0L
            var seen = 0
            for (file in all) {
                val name = file.relativeTo(to.parentFile!!).invariantSeparatorsPath
                zip.putNextEntry(ZipEntry(if (file.isDirectory) "$name/" else name).apply { time = file.lastModified() })
                if (file.isFile) file.inputStream().use {
                    seen++
                    while (true) {
                        if (stopped()) throw Trouble(Why.STOPPED)
                        val n = it.read(buffer)
                        if (n < 0) break
                        zip.write(buffer, 0, n)
                        bytes += n
                        if (out.channel.position() > room) throw Trouble(Why.NO_SPACE)
                        progress(Progress(name, seen, files, bytes, total))
                    }
                }
                zip.closeEntry()
            }
        }
        if (to.exists() || !partly.renameTo(to)) throw IOException("No name")
    } finally {
        partly.delete()
    }
}

/** Deletes [files] with all that is in them, and returns how many things could not be deleted. */
fun delete(files: List<File>, stopped: () -> Boolean = { false }, progress: (Progress) -> Unit = {}): Int {
    val all = tree(files, stopped)
    var failed = 0
    for ((i, file) in all.asReversed().withIndex()) { // what is in a folder before the folder
        if (stopped()) throw Trouble(Why.STOPPED)
        progress(Progress(file.name, i + 1, all.size, 0, 0))
        if (!file.delete()) failed++
    }
    return failed
}
