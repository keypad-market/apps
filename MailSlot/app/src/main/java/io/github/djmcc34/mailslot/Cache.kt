package io.github.djmcc34.mailslot

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

const val MAX_MESSAGES = 100
const val MAX_BYTES = 25L * 1024 * 1024
private const val VERSION = "mail1"
private const val BODY_VERSION = "mail2"

/** The timed check has a Cache of its own, so they share a lock. */
private val lock = Any()

/** Copies of mail on the phone, a folder for each account. All of it can be fetched again. */
class Cache(private val dir: File, private val maxBytes: Long = MAX_BYTES) {
    private fun home(a: Account) = File(dir, a.id.toString())
    private fun listFile(a: Account, box: Box) = File(home(a), "$box.txt")
    private fun bodyFile(a: Account, box: Box, uid: Long) = File(home(a), "$box-$uid.txt")

    fun list(a: Account, box: Box): Listing {
        val lines = read(listFile(a, box)) ?: return Listing()
        return try {
            Listing(lines[0][0].toLong(), lines.drop(1).map { header(it) }, lines[0][1].toBoolean())
        } catch (_: RuntimeException) {
            Listing() // unreadable; the next refresh replaces it
        }
    }

    private fun header(f: List<String>) =
        Header(f[0].toLong(), f[1], f[2], f[3], f[4], f[5].toLong(), f[6].toBoolean(), f[7].toBoolean())

    /** Keeps the newest 100 messages of the account, counted over all its folders. */
    fun save(a: Account, box: Box, listing: Listing) = synchronized(lock) {
        val all = Box.entries.associateWith { if (it == box) listing else list(a, it) }
        val oldest = all.values.flatMap { it.headers }.map { it.date }.sortedDescending().getOrNull(MAX_MESSAGES - 1) ?: Long.MIN_VALUE
        var room = MAX_MESSAGES
        for ((b, l) in all) {
            val keep = l.headers.takeWhile { it.date >= oldest }.take(room)
            room -= keep.size
            if (b != box && keep.size == l.headers.size) continue
            write(listFile(a, b), listOf(listOf(l.validity, l.more || keep.size < l.headers.size)) +
                keep.map { listOf(it.uid, it.from, it.address, it.to, it.subject, it.date, it.seen, it.files) })
            val bodies = keep.mapTo(HashSet()) { bodyFile(a, b, it.uid).name }
            home(a).listFiles().orEmpty().filter { it.name.startsWith("$b-") && it.name !in bodies }.forEach { it.delete() }
        }
    }

    fun body(a: Account, box: Box, uid: Long): List<Block>? = try {
        read(bodyFile(a, box, uid), BODY_VERSION)?.map {
            when (it[0]) {
                "W" -> Words(it[1])
                "L" -> Link(it[1], it[2])
                "O" -> Origin(it[1], it[2], it[3])
                "F" -> FileInfo(it[1], it[2].toLong(), it[3])
                else -> Cut
            }
        }
    } catch (_: RuntimeException) {
        null
    }

    fun saveBody(a: Account, box: Box, header: Header, blocks: List<Block>) = synchronized(lock) {
        val file = bodyFile(a, box, header.uid)
        write(file, blocks.map {
            when (it) {
                is Words -> listOf("W", it.text)
                is Link -> listOf("L", it.label, it.url)
                is FileInfo -> listOf("F", it.name, it.size, it.path)
                is Origin -> listOf("O", it.id, it.references, it.replyTo)
                Cut -> listOf("C")
            }
        }, BODY_VERSION)
        file.setLastModified(header.date) // so that trim() can tell which message is the oldest
        trim()
    }

    private fun trim() {
        var used = used()
        if (used <= maxBytes) return
        for (f in files().filter { '-' in it.name }.sortedBy { it.lastModified() }) {
            used -= f.length()
            f.delete()
            if (used <= maxBytes) return
        }
    }

    private fun files() = dir.walkTopDown().filter { it.isFile }.toList()

    fun used(): Long = files().sumOf { it.length() }

    fun remove(a: Account) = synchronized(lock) { home(a).deleteRecursively() }

    fun clear() = synchronized(lock) { dir.deleteRecursively() }

    private fun read(file: File, version: String = VERSION): List<List<String>>? {
        val lines = try {
            file.readText().split('\n')
        } catch (_: IOException) {
            return null
        }
        if (lines[0] != version) return null
        return lines.drop(1).map { line -> line.split('\t').map(::unescape) }
    }

    private fun write(file: File, rows: List<List<Any>>, version: String = VERSION) {
        file.parentFile!!.mkdirs()
        writeSafely(file, (listOf(version) + rows.map { row -> row.joinToString("\t") { escape(it.toString()) } }).joinToString("\n"))
    }
}

/** The old file stays whole until the new one is safely on the disk, also when the battery is pulled out. */
fun writeSafely(file: File, text: String) {
    val fresh = File(file.path + ".new")
    FileOutputStream(fresh).use {
        it.write(text.toByteArray())
        it.fd.sync()
    }
    Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}

fun escape(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

private val ESCAPED = Regex("\\\\(.)")

fun unescape(s: String) = if ('\\' !in s) s else ESCAPED.replace(s) {
    when (it.groupValues[1]) {
        "t" -> "\t"
        "n" -> "\n"
        "r" -> "\r"
        else -> it.groupValues[1]
    }
}
