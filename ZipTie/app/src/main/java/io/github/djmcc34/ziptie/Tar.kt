package io.github.djmcc34.ziptie

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.BitSet
import java.util.zip.GZIPInputStream

private const val BLOCK = 512

/** Whether a block starts a file in a tar: its checksum is right. */
fun isTar(block: ByteArray): Boolean {
    val sum = block.indices.sumOf { if (it in 148..155) 32 else block[it].toInt() and 255 }
    return block[0].toInt() != 0 && try {
        octal(block, 148, 8) == sum.toLong()
    } catch (_: Trouble) {
        false
    }
}

private fun octal(block: ByteArray, at: Int, n: Int): Long {
    if (block[at].toInt() and 0x80 != 0) { // too large for octal: a plain number after the first byte
        var value = block[at].toLong() and 0x7F
        for (i in at + 1 until at + n) {
            if (value > Long.MAX_VALUE shr 8) throw Trouble(Why.DAMAGED)
            value = value shl 8 or (block[i].toLong() and 255)
        }
        return value
    }
    val digits = String(block, at, n, Charsets.ISO_8859_1).trim('\u0000', ' ')
    return if (digits.isEmpty()) 0 else digits.toLongOrNull(8)?.takeIf { it >= 0 } ?: throw Trouble(Why.DAMAGED)
}

/** Nothing in a tar says where the files are, so this goes through it from the start each time. */
class TarArchive(private val file: File, private val packed: Boolean) : Archive {
    override fun walk(wanted: BitSet, stopped: () -> Boolean, each: (Item, InputStream) -> Unit) = RandomAccessFile(file, "r").use { raw ->
        val slice = Slice(raw, 0, raw.length())
        val from = if (packed) BufferedInputStream(gunzip(slice), 1 shl 16) else slice.buffered()
        try {
            read(from, stopped, each)
        } catch (e: Trouble) {
            throw e
        } catch (_: IOException) { // from the unzipping
            throw Trouble(Why.DAMAGED)
        }
    }

    private fun read(from: InputStream, stopped: () -> Boolean, each: (Item, InputStream) -> Unit) {
        val block = ByteArray(BLOCK)
        var index = 0
        var longName: ByteArray? = null
        var more = emptyMap<String, String>()
        while (true) {
            if (stopped()) throw Trouble(Why.STOPPED)
            val n = from.fill(block)
            if (n == 0 || n == BLOCK && block.all { it.toInt() == 0 }) return
            if (n < BLOCK || !isTar(block)) throw Trouble(Why.DAMAGED)
            val type = block[156].toInt().toChar()
            var size = octal(block, 124, 12)
            if (type in "LKxg") { // about the next file: a long name, or a list of values
                if (size > 1 shl 20) throw Trouble(Why.DAMAGED)
                val data = from.exactly(size.toInt())
                skip(from, padding(size), stopped)
                if (type == 'L') longName = data else if (type == 'x') more = values(data)
                continue
            }
            more["size"]?.let { size = it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: throw Trouble(Why.DAMAGED) }
            if (type in "123456") size = 0 // links, devices and folders have no data
            val name = more["path"] ?: text(longName?.until0() ?: name(block), Charsets.ISO_8859_1)
            val sparse = type == 'S' || more.keys.any { it.startsWith("GNU.sparse") } // with holes in it
            val kind = when (type) {
                '0', '\u0000', '7', 'S' -> if (name.endsWith("/")) Kind.FOLDER else Kind.FILE
                '5' -> Kind.FOLDER
                else -> Kind.OTHER
            }
            longName = null
            more = emptyMap()
            val body = Body(from, size, sparse)
            each(Item(index++, safePath(name), size, kind), body)
            skip(from, body.left + padding(size), stopped)
        }
    }

    private fun name(block: ByteArray): ByteArray {
        val name = block.copyOfRange(0, 100).until0()
        val prefix = if (String(block, 257, 6, Charsets.ISO_8859_1) == "ustar\u0000") block.copyOfRange(345, 500).until0() else ByteArray(0)
        return if (prefix.isEmpty()) name else prefix + '/'.code.toByte() + name
    }

    private fun ByteArray.until0() = indexOf(0).let { if (it < 0) this else copyOf(it) }

    private fun padding(size: Long) = (BLOCK - size % BLOCK) % BLOCK

    /** Lines like "19 path=some/name", where the number is the length of the line. */
    private fun values(data: ByteArray): Map<String, String> {
        val values = HashMap<String, String>()
        var at = 0
        while (at < data.size) {
            val space = (at until minOf(data.size, at + 9)).firstOrNull { data[it].toInt() == ' '.code } ?: throw Trouble(Why.DAMAGED)
            val end = at + (String(data, at, space - at, Charsets.ISO_8859_1).toIntOrNull() ?: throw Trouble(Why.DAMAGED))
            if (end <= space + 1 || end > data.size) throw Trouble(Why.DAMAGED)
            val line = String(data, space + 1, end - space - 2, Charsets.UTF_8)
            values[line.substringBefore('=')] = line.substringAfter('=', "")
            at = end
        }
        return values
    }

    private fun skip(from: InputStream, size: Long, stopped: () -> Boolean) {
        var left = size
        val nowhere = ByteArray(8192)
        while (left > 0) {
            if (stopped()) throw Trouble(Why.STOPPED)
            // A plain file jumps, and only stops early at its end.
            val n = if (packed) from.read(nowhere, 0, minOf(left, 8192L).toInt()).toLong() else from.skip(left)
            if (n <= 0) throw Trouble(Why.DAMAGED)
            left -= n
        }
    }

    private class Body(private val from: InputStream, var left: Long, private val sparse: Boolean) : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (sparse) throw Trouble(Why.UNSUPPORTED)
            if (left == 0L) return -1
            val n = from.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw Trouble(Why.DAMAGED)
            left -= n
            return n
        }
    }
}

private fun gunzip(from: InputStream) = GZIPInputStream(from, 1 shl 15)

/** One packed file. */
class GzArchive(private val file: File) : Archive {
    override fun walk(wanted: BitSet, stopped: () -> Boolean, each: (Item, InputStream) -> Unit) = RandomAccessFile(file, "r").use { raw ->
        if (raw.length() < 18) throw Trouble(Why.DAMAGED)
        val name = file.name.let { if (it.endsWith(".gz", true)) it.dropLast(3) else "$it.unpacked" }
        // The last four bytes tell the size, but only its lowest 32 bits, and only of the last part when there are several.
        val told = Slice(raw, raw.length() - 4, 4).exactly(4).le(0, 4)
        val packed = Slice(raw, 0, raw.length())
        try {
            each(Item(0, safePath(name), if (told < raw.length() / 2) -1 else told, Kind.FILE, sure = false), gunzip(packed))
        } catch (e: Trouble) {
            throw e
        } catch (_: IOException) {
            throw Trouble(Why.DAMAGED)
        }
    }
}
