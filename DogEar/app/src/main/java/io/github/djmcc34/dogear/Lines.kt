package io.github.djmcc34.dogear

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset

/** Longer lines are cut, in bytes: laying out a whole file without line breaks would take forever. */
private const val LONGEST = 4000
private const val CHUNK = 1 shl 14
private const val LINES = 64

/**
 * The lines of a text file of any size. [read] goes through the file once and remembers only where every chunk of some lines
 * begins; the text itself is read when it is asked for. Lines can be asked for while [read] is still busy.
 */
class Lines(file: File, private val encoding: String, private val longest: Int = LONGEST) : Closeable {
    private val data = RandomAccessFile(file, "r")
    private val charset = Charset.forName(encoding)
    private val unit = if (encoding.startsWith("UTF-16")) 2 else 1

    private var offsets = LongArray(64)
    private var firsts = IntArray(64)
    private var chunks = 0
    private var end = 0L
    @Volatile var size = data.length()
        private set

    /** How many lines were found so far. */
    var count = 0
        @Synchronized get
        private set
    var complete = false
        @Synchronized get
        private set

    private val recent = object : LinkedHashMap<Int, List<String>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Int, List<String>>) = size > 8
    }

    @Synchronized private fun fill(at: Long, buffer: ByteArray, from: Int): Int {
        data.seek(at)
        var n = from
        while (n < buffer.size) {
            val more = data.read(buffer, n, buffer.size - n)
            if (more < 0) break
            n += more
        }
        return n
    }

    /** While the file is [growing], its end isn't the end yet. */
    fun read(stopped: () -> Boolean = { false }, growing: () -> Boolean = { false }, progress: () -> Unit = {}) {
        var whole = !growing()
        size = data.length()
        var buffer = ByteArray(1 shl 16)
        var n = fill(0, buffer, 0)
        var at = mark(buffer, n).toLong() // where the buffer begins in the file, plus from
        var from = at.toInt()
        var chunkStart = at
        var inChunk = 0
        while (!stopped()) {
            val last = whole && at - from + n >= size
            val to = lineEnd(buffer, from, n, last)
            if (to == null) {
                if (last) break
                val rest = n - from
                buffer = buffer.copyInto(if (rest == buffer.size) ByteArray(rest * 2) else buffer, 0, from, n)
                n = fill(at + rest, buffer, rest)
                from = 0
                if (n == rest) {
                    if (whole) break // the file got shorter
                    Thread.sleep(if (count == 0) 50 else 300)
                    whole = !growing() // asked before the size, as the last lines may come in between
                    size = data.length()
                }
                progress()
                continue
            }
            at += to - from
            from = to
            inChunk++
            if (inChunk == LINES || at - chunkStart >= CHUNK) {
                add(chunkStart, inChunk, at)
                chunkStart = at
                inChunk = 0
            }
        }
        if (inChunk > 0) add(chunkStart, inChunk, at)
        synchronized(this) { complete = true }
        progress()
    }

    @Synchronized private fun add(start: Long, lines: Int, to: Long) {
        if (chunks == offsets.size) {
            offsets = offsets.copyOf(chunks * 2)
            firsts = firsts.copyOf(chunks * 2)
        }
        offsets[chunks] = start
        firsts[chunks++] = count
        count += lines
        end = to
    }

    /** The bytes that only tell the encoding. */
    private fun mark(buffer: ByteArray, n: Int): Int {
        val mark = when (encoding) {
            "UTF-8" -> intArrayOf(0xEF, 0xBB, 0xBF)
            "UTF-16LE" -> intArrayOf(0xFF, 0xFE)
            "UTF-16BE" -> intArrayOf(0xFE, 0xFF)
            else -> return 0
        }
        return if (n >= mark.size && mark.indices.all { buffer[it] == mark[it].toByte() }) mark.size else 0
    }

    private fun char(b: ByteArray, i: Int) = when {
        unit == 1 -> b[i].toInt() and 255
        encoding == "UTF-16LE" -> (b[i].toInt() and 255) or (b[i + 1].toInt() and 255 shl 8)
        else -> (b[i + 1].toInt() and 255) or (b[i].toInt() and 255 shl 8)
    }

    /** Where the line that begins at [from] ends, with its line break; null when the bytes up to [n] don't tell. */
    private fun lineEnd(b: ByteArray, from: Int, n: Int, last: Boolean): Int? {
        var i = from
        var space = -1
        while (i + unit <= n) {
            val c = char(b, i)
            i += unit
            when (c) {
                10 -> return i
                13 -> return if (i + unit <= n) (if (char(b, i) == 10) i + unit else i) else if (last) i else null
                32 -> space = i
            }
            if (i - from < longest) continue
            if (space > 0) return space
            // Not in the middle of a letter.
            if (unit == 2 && c in 0xD800..0xDBFF) return i - 2
            if (encoding == "UTF-8") {
                if (i == n) return if (last) n else null
                while (b[i].toInt() and 0xC0 == 0x80 && i > from + 1) i--
            }
            return i
        }
        return if (last && n > from) n else null
    }

    @Synchronized private fun chunkOf(line: Int): Int {
        var low = 0
        var high = chunks - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (firsts[middle] <= line) low = middle else high = middle - 1
        }
        return low
    }

    @Synchronized fun line(index: Int): String {
        if (index !in 0 until count) return ""
        val chunk = chunkOf(index)
        val lines = recent.getOrPut(chunk) {
            val bytes = bytes(chunk)
            buildList {
                var from = 0
                while (from < bytes.size) {
                    val to = lineEnd(bytes, from, bytes.size, true) ?: break
                    add(String(bytes, from, to - from, charset).trimEnd('\n', '\r'))
                    from = to
                }
            }
        }
        return lines.getOrElse(index - firsts[chunk]) { "" }
    }

    private fun bytes(chunk: Int): ByteArray {
        val start = offsets[chunk]
        val bytes = ByteArray(((if (chunk + 1 < chunks) offsets[chunk + 1] else end) - start).toInt())
        val n = fill(start, bytes, 0)
        return if (n == bytes.size) bytes else bytes.copyOf(n)
    }

    /** All the text of the chunk that [line] is in, for searching: much faster than line by line. */
    fun around(line: Int): String {
        val bytes = synchronized(this) { bytes(chunkOf(line)) }
        return String(bytes, charset)
    }

    /** The first line of the next chunk. */
    @Synchronized fun after(line: Int): Int {
        val next = chunkOf(line) + 1
        return if (next < chunks) firsts[next] else count
    }

    /** How far into the file a line is, from 0 to 1. */
    @Synchronized fun place(line: Int): Float {
        if (chunks == 0 || size == 0L) return 0f
        val chunk = chunkOf(line)
        val lines = (if (chunk + 1 < chunks) firsts[chunk + 1] else count) - firsts[chunk]
        val next = if (chunk + 1 < chunks) offsets[chunk + 1] else end
        return ((offsets[chunk] + (next - offsets[chunk]) * (line - firsts[chunk]).toDouble() / lines) / size).toFloat().coerceIn(0f, 1f)
    }

    /** The first line at or after [place]. */
    fun lineAt(place: Float): Int {
        var low = 0
        var high = count - 1
        while (low < high) {
            val middle = (low + high) / 2
            if (place(middle) < place) low = middle + 1 else high = middle
        }
        return maxOf(low, 0)
    }

    @Synchronized override fun close() = data.close()
}

/** Like indexOf with ignoreCase, which is many times slower: it compares the whole word at every letter. */
fun String.find(word: String, from: Int): Int {
    val (small, large) = word[0].lowercaseChar() to word[0].uppercaseChar()
    for (i in from..length - word.length) {
        val c = this[i]
        if ((c == small || c == large) && regionMatches(i, word, 0, word.length, ignoreCase = true)) return i
    }
    return -1
}
