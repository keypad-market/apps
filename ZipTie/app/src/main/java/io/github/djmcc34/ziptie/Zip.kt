package io.github.djmcc34.ziptie

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.BitSet
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/** Android's ZipFile doesn't tell links, passwords or wrong checksums, so this reads the list at the end of the file itself. */
class ZipArchive(private val file: File) : Archive {
    private class Record(val item: Item, val method: Int, val crc: Long, val packed: Long, val offset: Long)

    override fun walk(wanted: BitSet, stopped: () -> Boolean, each: (Item, InputStream) -> Unit) = RandomAccessFile(file, "r").use { zip ->
        for (record in records(zip)) {
            if (stopped()) throw Trouble(Why.STOPPED)
            // Opened when it is read, so that one bad file doesn't stop the others.
            each(record.item, object : InputStream() {
                val data by lazy { data(zip, record) }
                override fun read() = data.read()
                override fun read(b: ByteArray, off: Int, len: Int) = data.read(b, off, len)
            })
        }
    }

    private fun records(zip: RandomAccessFile): List<Record> {
        val size = zip.length()
        val tail = ByteArray(minOf(size, 22L + 65535).toInt())
        zip.seek(size - tail.size)
        zip.readFully(tail)
        val at = (tail.size - 22 downTo 0).firstOrNull { tail.le(it, 4) == 0x06054B50L && it + 22 + tail.le(it + 20, 2) <= tail.size }
            ?: throw Trouble(Why.DAMAGED)
        var end = size - tail.size + at // where the list ends
        var parts = tail.le(at + 4, 2)
        var length = tail.le(at + 12, 4)
        var start = tail.le(at + 16, 4)
        val locator = at - 20
        if (locator >= 0 && tail.le(locator, 4) == 0x07064B50L) { // the large kind
            end = tail.le(locator + 8, 8)
            if (tail.le(locator + 16, 4) > 1) throw Trouble(Why.SPLIT)
            if (end < 0 || end > size - 56) throw Trouble(Why.DAMAGED)
            val large = Slice(zip, end, 56).exactly(56)
            if (large.le(0, 4) != 0x06064B50L) throw Trouble(Why.DAMAGED)
            parts = large.le(16, 4)
            length = large.le(40, 8)
            start = large.le(48, 8)
        }
        if (parts != 0L) throw Trouble(Why.SPLIT)
        // Other data may stand before the archive; all places in it are off by that much then.
        val shift = end - length - start
        if (length < 0 || start < 0 || shift < 0) throw Trouble(Why.DAMAGED)

        val list = Slice(zip, end - length, length).buffered()
        val records = ArrayList<Record>()
        var left = length
        while (left >= 46) {
            val head = list.exactly(46)
            if (head.le(0, 4) != 0x02014B50L) throw Trouble(Why.DAMAGED)
            if (records.size == MAX_FILES) throw Trouble(Why.TOO_MANY)
            val name = list.exactly(head.le(28, 2).toInt())
            val extra = list.exactly(head.le(30, 2).toInt())
            val comment = head.le(32, 2)
            list.exactly(comment.toInt())
            left -= 46 + name.size + extra.size + comment
            records += record(records.size, head, name, extra, shift)
        }
        if (left != 0L) throw Trouble(Why.DAMAGED)

        // Files that share the same data are how a small zip unpacks to a huge one.
        var last = 0L
        for (r in records.sortedBy { it.offset }) {
            if (r.offset < last || r.packed < 0 || r.packed > size || r.offset + 30 + r.packed > end - length) throw Trouble(Why.DAMAGED)
            last = r.offset + 30 + r.packed
        }
        return records
    }

    private fun record(index: Int, head: ByteArray, name: ByteArray, extra: ByteArray, shift: Long): Record {
        var packed = head.le(20, 4)
        var size = head.le(24, 4)
        var offset = head.le(42, 4)
        var at = 0
        while (at + 4 <= extra.size) {
            val id = extra.le(at, 2)
            val end = at + 4 + extra.le(at + 2, 2).toInt()
            if (end > extra.size) break
            if (id == 1L) { // the numbers that didn't fit
                var p = at + 4
                fun large(old: Long) = if (old != 0xFFFFFFFFL || p + 8 > end) old else extra.le(p, 8).also { p += 8 }
                size = large(size)
                packed = large(packed)
                offset = large(offset)
            }
            at = end
        }
        if (size < 0 || packed < 0 || offset < 0) throw Trouble(Why.DAMAGED)
        val flags = head.le(8, 2).toInt()
        val path = if (flags and 0x800 != 0) String(name, Charsets.UTF_8) else text(name, OLD)
        val host = head[5].toInt()
        val type = if (host == 3 || host == 19) (head.le(38, 4) shr 28).toInt() else 0 // Unix and Mac also tell what it is
        val kind = when {
            type != 0 && type != 4 && type != 8 -> Kind.OTHER
            type == 4 || path.endsWith("/") || path.endsWith("\\") -> Kind.FOLDER
            else -> Kind.FILE
        }
        return Record(Item(index, safePath(path), size, kind, flags and 1 != 0), head.le(10, 2).toInt(), head.le(16, 4), packed, offset + shift)
    }

    private fun data(zip: RandomAccessFile, record: Record): InputStream {
        if (record.item.locked) throw Trouble(Why.PASSWORD)
        val head = Slice(zip, record.offset, 30).exactly(30)
        if (head.le(0, 4) != 0x04034B50L) throw Trouble(Why.DAMAGED)
        val raw = Slice(zip, record.offset + 30 + head.le(26, 2) + head.le(28, 2), record.packed)
        val data = when (record.method) {
            0 -> raw
            8 -> object : InflaterInputStream(raw, Inflater(true), 1 shl 15) {
                override fun close() = inf.end()
            }
            else -> throw Trouble(Why.UNSUPPORTED)
        }
        return Checked(data, record.item.size, record.crc)
    }

    private companion object {
        val OLD: Charset = if (Charset.isSupported("IBM437")) Charset.forName("IBM437") else Charsets.ISO_8859_1
    }
}

/** Makes sure that data has the promised size and checksum. */
private class Checked(private val from: InputStream, private var left: Long, private val crc: Long) : InputStream() {
    private val sum = CRC32()
    private var ended = false

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (ended) return -1
        val n = try {
            from.read(b, off, len)
        } catch (_: EOFException) {
            throw Trouble(Why.DAMAGED)
        }
        if (n > 0) {
            sum.update(b, off, n)
            left -= n
            if (left < 0) throw Trouble(Why.DAMAGED)
        } else if (n < 0) {
            ended = true
            from.close()
            if (left != 0L || sum.value != crc) throw Trouble(Why.DAMAGED)
        }
        return n
    }
}
