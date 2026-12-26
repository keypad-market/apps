package io.github.djmcc34.ziptie

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.BitSet
import java.util.zip.GZIPInputStream

/** More than this in one archive is refused: the list has to fit in memory, and nobody wants 100,000 files on a phone. */
const val MAX_FILES = 10_000

enum class Why { DAMAGED, PASSWORD, SPLIT, UNSUPPORTED, OLD_SOLID, TOO_LARGE, TOO_MANY, NO_SPACE, DIED, NOT_ARCHIVE, STOPPED }

/** What is wrong with an archive. */
class Trouble(val why: Why, detail: String? = null) : IOException(detail ?: why.name)

enum class Kind { FILE, FOLDER, OTHER }

/**
 * Something in an archive. [path] is null when the name could lead out of the folder it is unpacked in. [size] is -1 when the
 * archive doesn't tell, and not [sure] when it can be wrong. [Kind.OTHER] is a link or a device: these are never unpacked.
 */
class Item(val index: Int, val path: String?, val size: Long, val kind: Kind, val locked: Boolean = false, val sure: Boolean = size >= 0)

interface Archive {
    /** Goes through all items in the order of the archive. The data of an item can only be read when its index is in [wanted]. */
    fun walk(wanted: BitSet, stopped: () -> Boolean, each: (Item, InputStream) -> Unit)
}

/** What can be unpacked, and how much can't. */
class Contents(val items: List<Item>, val links: Int, val unsafe: Int, val locked: Int)

fun list(archive: Archive, stopped: () -> Boolean = { false }): Contents {
    val items = ArrayList<Item>()
    var links = 0
    var unsafe = 0
    var seen = 0
    archive.walk(BitSet(), stopped) { item, _ ->
        if (++seen > MAX_FILES) throw Trouble(Why.TOO_MANY)
        when {
            item.kind == Kind.OTHER -> links++
            item.path == null -> unsafe++
            else -> items += item
        }
    }
    val files = items.filter { it.kind == Kind.FILE }
    val locked = files.count { it.locked }
    if (locked > 0 && locked == files.size) throw Trouble(Why.PASSWORD)
    return Contents(items, links, unsafe, locked)
}

private val ZIP = byteArrayOf(0x50, 0x4B, 3, 4)
private val EMPTY_ZIP = byteArrayOf(0x50, 0x4B, 5, 6)
private val SPLIT_ZIP = byteArrayOf(0x50, 0x4B, 7, 8)
private val RAR = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 7)
private val SEVEN = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)
private val PART = Regex("\\.(\\d{3}|z\\d\\d|r\\d\\d)$", RegexOption.IGNORE_CASE)

fun ByteArray.starts(with: ByteArray) = size >= with.size && with.indices.all { this[it] == with[it] }

/** Opens a file by what is in it, not by its name. RAR and 7z go to [native]. */
fun openArchive(file: File, native: (File) -> Archive): Archive {
    val head = ByteArray(512)
    val n = file.inputStream().use { it.fill(head) }
    val start = head.copyOf(n)
    return when {
        start.starts(SPLIT_ZIP) -> throw Trouble(Why.SPLIT)
        start.starts(ZIP) || start.starts(EMPTY_ZIP) -> ZipArchive(file)
        start.starts(RAR) -> {
            rarTrouble(start)?.let { throw Trouble(it) }
            native(file)
        }
        start.starts(SEVEN) -> {
            // Where the list of files is; it comes last, so a part of an archive doesn't have it.
            val end = if (n < 32) -1 else start.le(12, 8) + start.le(20, 8) + 32
            if (end < 32 || end > file.length()) throw Trouble(if (PART.containsMatchIn(file.name)) Why.SPLIT else Why.DAMAGED)
            native(file)
        }
        n >= 2 && start.le(0, 2) == 0x8B1FL -> if (hasTar(file)) TarArchive(file, true) else GzArchive(file)
        n == 512 && isTar(head) -> TarArchive(file, false)
        PART.containsMatchIn(file.name) -> throw Trouble(Why.SPLIT)
        else -> throw Trouble(Why.NOT_ARCHIVE)
    }
}

private fun hasTar(file: File): Boolean = try {
    val head = ByteArray(512)
    file.inputStream().use { GZIPInputStream(it).fill(head) == 512 && isTar(head) }
} catch (_: IOException) {
    throw Trouble(Why.DAMAGED)
}

/** Split archives and those with a hidden list say so at the start. libarchive would call them damaged. */
fun rarTrouble(start: ByteArray): Why? {
    if (start.size < 24) return Why.DAMAGED
    if (start[6].toInt() == 0) { // up to RAR 4: signature 7, checksum 2, type 1, flags 2
        val flags = start.le(10, 2).toInt()
        return if (flags and 0x80 != 0) Why.PASSWORD else if (flags and 1 != 0) Why.SPLIT else null
    }
    var at = 12 // signature 8, checksum 4
    fun number(): Long {
        var value = 0L
        for (shift in 0..56 step 7) {
            val b = start[at++].toLong()
            value = value or (b and 127 shl shift)
            if (b >= 0 || at == start.size) break
        }
        return value
    }
    number() // size
    val type = number()
    if (at + 3 >= start.size) return Why.DAMAGED
    if (type == 4L) return Why.PASSWORD
    val flags = number()
    if (flags and 1 != 0L) number()
    return if (type == 1L && at < start.size && number() and 1 != 0L) Why.SPLIT else null
}

/** A number of [n] bytes with the lowest first. */
fun ByteArray.le(at: Int, n: Int): Long {
    var value = 0L
    for (i in n - 1 downTo 0) value = value shl 8 or (this[at + i].toLong() and 255)
    return value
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

fun InputStream.exactly(n: Int): ByteArray = ByteArray(n).also { if (fill(it) < n) throw Trouble(Why.DAMAGED) }

fun text(bytes: ByteArray, otherwise: Charset): String = try {
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
} catch (_: CharacterCodingException) {
    String(bytes, otherwise)
}

/** A part of a file, read only once it is needed. */
class Slice(private val file: RandomAccessFile, private var at: Long, length: Long) : InputStream() {
    private val end = at + length

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (at >= end) return -1
        file.seek(at)
        return file.read(b, off, minOf(len.toLong(), end - at).toInt()).also { if (it > 0) at += it }
    }

    override fun skip(n: Long) = n.coerceIn(0, maxOf(0, end - at)).also { at += it }
}

fun Slice.buffered() = BufferedInputStream(this, 1 shl 16)
