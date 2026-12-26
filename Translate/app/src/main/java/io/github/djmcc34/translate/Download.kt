package io.github.djmcc34.translate

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream

class Stopped : IOException()
class Damaged(name: String) : IOException(name)

/**
 * Gets [language] into its folder in [root]. Files that arrived whole stay when it fails or is [stopped], so that trying again goes on
 * from there. [connect] opens a path of Mozilla's storage, [progress] gets the bytes so far.
 */
fun download(language: Language, root: File, connect: (String) -> InputStream, stopped: () -> Boolean, progress: (Long) -> Unit) {
    val target = File(root, language.code)
    if (target.isDirectory) return
    val folder = File(root, language.code + ".part")
    if (!folder.isDirectory && !folder.mkdirs()) throw IOException(folder.path)
    var before = 0L
    for (part in language.parts) {
        val file = File(folder, part.name)
        if (!file.exists()) {
            val new = File(folder, part.name + ".new")
            connect(part.path).use { fetch(it, part, new, stopped) { bytes -> progress(before + bytes) } }
            if (!new.renameTo(file)) throw IOException(file.path)
        }
        before += part.packed
        progress(before)
    }
    if (!folder.renameTo(target)) throw IOException(target.path)
}

private fun fetch(from: InputStream, part: Part, to: File, stopped: () -> Boolean, progress: (Long) -> Unit) {
    val digest = MessageDigest.getInstance("MD5")
    var packed = 0L
    val counted = object : DigestInputStream(from, digest) {
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (stopped()) throw Stopped()
            return super.read(b, off, len).also { if (it > 0) { packed += it; progress(packed) } }
        }
    }
    val buffer = ByteArray(1 shl 16)
    var size = 0L
    FileOutputStream(to).use { out ->
        val unpacking = GZIPInputStream(counted, buffer.size)
        while (true) {
            val n = unpacking.read(buffer)
            if (n < 0) break
            size += n
            if (size > part.unpacked) throw Damaged(part.name)
            out.write(buffer, 0, n)
        }
        out.fd.sync() // the new name must not be on the disk before the content
    }
    while (counted.read(buffer, 0, buffer.size) >= 0) Unit
    if (size != part.unpacked || Base64.getEncoder().encodeToString(digest.digest()) != part.md5) throw Damaged(part.name)
}

/** The bytes still to come, unpacked: what must be free. */
fun missing(language: Language, root: File) =
    language.parts.filter { !File(root, "${language.code}.part/${it.name}").exists() }.sumOf { it.unpacked }

/** What [language] takes up, also when only a part of it has arrived. */
fun onDisk(language: Language, root: File) =
    listOf("", ".part").sumOf { end -> File(root, language.code + end).listFiles().orEmpty().sumOf { it.length() } }

/** Renamed first, so that a language that is only half deleted is never used. */
fun delete(language: Language, root: File): Boolean {
    val gone = File(root, language.code + ".gone")
    gone.deleteRecursively()
    File(root, language.code).renameTo(gone)
    return gone.deleteRecursively() and File(root, language.code + ".part").deleteRecursively()
}
