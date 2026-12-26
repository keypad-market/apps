package io.github.djmcc34.ziptie

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.BitSet

/**
 * A RAR or 7z archive, read by unpack.c in another process, which sends it all through a pipe. That process handles files from
 * anywhere, so what it sends is not trusted more than the archive itself. [start] gives it the wanted items and returns the pipe.
 */
class WireArchive(private val start: (BitSet) -> InputStream) : Archive {
    override fun walk(wanted: BitSet, stopped: () -> Boolean, each: (Item, InputStream) -> Unit) = start(wanted).use { pipe ->
        val from = DataInputStream(BufferedInputStream(pipe, 1 shl 16))
        try {
            var index = 0
            while (true) {
                if (stopped()) throw Trouble(Why.STOPPED)
                when (from.readUnsignedByte()) {
                    ENTRY -> {
                        val kind = Kind.entries.getOrNull(from.readUnsignedByte()) ?: throw Trouble(Why.DAMAGED)
                        val locked = from.readUnsignedByte() != 0
                        val size = from.readLong().coerceAtLeast(-1)
                        val path = words(from)
                        val body = Body(from)
                        each(Item(index++, safePath(path), size, kind, locked), body)
                        body.finish(stopped)
                    }
                    FAILED -> throw failed(from)
                    END -> return
                    else -> throw Trouble(Why.DAMAGED)
                }
            }
        } catch (_: EOFException) {
            throw Trouble(if (stopped()) Why.STOPPED else Why.DIED) // nothing said it was the end
        }
    }

    private class Body(private val from: DataInputStream) : InputStream() {
        private var left = 0
        private var ended = false

        /** The archive can't be read any further. */
        private var broken: Trouble? = null

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            broken?.let { throw it }
            if (len == 0) return 0
            while (left == 0) {
                if (ended) return -1
                when (from.readUnsignedByte()) {
                    DATA -> left = from.readInt().also { n -> if (n <= 0) throw Trouble(Why.DAMAGED).also { broken = it } }
                    ENTRY_END -> ended = true
                    ENTRY_FAILED -> {
                        ended = true
                        val memory = from.readUnsignedByte() != 0
                        throw reason(memory, false, words(from))
                    }
                    FAILED -> throw failed(from).also { broken = it }
                    else -> throw Trouble(Why.DAMAGED).also { broken = it }
                }
            }
            val n = from.read(b, off, minOf(len, left))
            if (n < 0) throw EOFException()
            left -= n
            return n
        }

        /** Goes to the next item, past what wasn't read. */
        fun finish(stopped: () -> Boolean) {
            val nowhere = ByteArray(8192)
            while (true) {
                if (stopped()) throw Trouble(Why.STOPPED)
                try {
                    if (read(nowhere, 0, nowhere.size) < 0) return
                } catch (e: Trouble) {
                    if (broken != null) throw e
                }
            }
        }
    }

    private companion object {
        const val ENTRY = 1
        const val DATA = 2
        const val ENTRY_END = 3
        const val ENTRY_FAILED = 4
        const val FAILED = 5
        const val END = 6

        fun words(from: DataInputStream) = String(ByteArray(from.readUnsignedShort()).also(from::readFully), Charsets.UTF_8)

        fun failed(from: DataInputStream): Trouble {
            val memory = from.readUnsignedByte() != 0
            val locked = from.readUnsignedByte() != 0
            return reason(memory, locked, words(from))
        }
    }
}

/** libarchive only explains itself in words. */
fun reason(memory: Boolean, locked: Boolean, words: String): Trouble = Trouble(when {
    words == "Stopped" -> Why.STOPPED
    memory || "ictionary size" in words -> Why.TOO_LARGE
    locked || "ncrypt" in words -> Why.PASSWORD
    "solid archive support" in words -> Why.OLD_SOLID
    "support" in words || "unavailable" in words -> Why.UNSUPPORTED
    else -> Why.DAMAGED
}, words)
