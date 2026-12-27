package io.github.djmcc34.rabbithole

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

private const val VERSION = 1
const val CACHE_LIMIT = 50_000_000L
const val KEPT = 100

/** Names an article in the lists and files. */
data class Key(val lang: String, val title: String)

// === SECTION: Writing and reading articles ===

private fun DataOutputStream.text(s: String) { val b = s.toByteArray(); writeInt(b.size); write(b) }

private fun DataInputStream.text(): String {
    val size = readInt()
    if (size !in 0..20_000_000) throw IOException("damaged")
    return String(ByteArray(size).also(::readFully))
}

private fun <T> DataInputStream.many(read: () -> T): List<T> {
    val size = readInt()
    if (size !in 0..1_000_000) throw IOException("damaged")
    return List(size) { read() }
}

private fun DataOutputStream.blocks(blocks: List<Block>) {
    writeInt(blocks.size)
    for (b in blocks) {
        writeChar(b.kind.code)
        writeInt(b.level)
        text(b.text)
        text(b.target)
        writeInt(b.spans.size)
        for (s in b.spans) { writeInt(s.start); writeInt(s.end); writeChar(s.kind.code); text(s.target) }
    }
}

private fun DataInputStream.blocks() = many {
    val kind = readChar()
    val level = readInt()
    val text = text()
    val target = text()
    Block(kind, level, text, many { Span(readInt(), readInt(), readChar(), text()) }, target)
}

private fun DataOutputStream.article(a: Article) {
    text(a.lang); text(a.title); writeLong(a.revision); writeLong(a.time)
    writeInt(a.contents.size)
    for (e in a.contents) { writeInt(e.level); text(e.title); text(e.anchor); writeInt(e.part) }
    writeInt(a.parts.size)
    for (p in a.parts) {
        text(p.section); text(p.title)
        writeBoolean(p.blocks != null)
        p.blocks?.let { blocks(it) }
    }
}

private fun DataInputStream.article() = Article(text(), text(), readLong(), readLong(), many { Entry(readInt(), text(), text(), readInt()) },
    many { Part(text(), text(), if (readBoolean()) blocks() else null) })

/** Whole or not at all: first under another name. */
private fun write(file: File, action: DataOutputStream.() -> Unit) {
    val folder = file.parentFile!!
    if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException(folder.path)
    val new = File.createTempFile("new", null, folder)
    try {
        new.outputStream().use { out ->
            DataOutputStream(out.buffered()).run { writeInt(VERSION); action(); flush() }
            out.fd.sync()
        }
        if (!new.renameTo(file)) throw IOException(file.path)
    } finally {
        new.delete()
    }
}

private fun <T> read(file: File, action: DataInputStream.() -> T): T? = try {
    if (!file.exists()) null else DataInputStream(file.inputStream().buffered()).use { if (it.readInt() == VERSION) it.action() else null }
} catch (_: IOException) { null }

// === SECTION: The files ===

/** Articles on the phone: the ones that are saved, and a cache with the last ones that were read. */
class Store(private val saved: File, private val cache: File, private val limit: Long = CACHE_LIMIT) {
    private fun name(key: Key) = MessageDigest.getInstance("SHA-1").digest("${key.lang}\n${key.title}".toByteArray()).joinToString("") { "%02x".format(it) }

    fun save(key: Key, article: Article) = write(File(saved, name(key))) { article(article) }
    fun saved(key: Key): Article? = read(File(saved, name(key))) { article() }
    fun isSaved(key: Key) = File(saved, name(key)).exists()
    fun removeSaved(key: Key) = File(saved, name(key)).delete()

    /** Without the text of its parts. */
    fun keepHead(key: Key, article: Article) {
        val folder = File(cache, name(key))
        if (cachedHead(key)?.revision != article.revision) folder.deleteRecursively()
        write(File(folder, "head")) { article(article) }
        trim(folder)
    }

    fun keepPart(key: Key, article: Article, i: Int, blocks: List<Block>) {
        val folder = File(cache, name(key))
        write(File(folder, "${article.revision}-$i")) { blocks(blocks) }
        trim(folder)
    }

    fun cachedHead(key: Key): Article? {
        val file = File(cache, name(key) + "/head")
        return read(file) { article() }?.also { file.parentFile?.setLastModified(System.currentTimeMillis()) }
    }

    fun cachedPart(key: Key, article: Article, i: Int): List<Block>? = read(File(cache, name(key) + "/${article.revision}-$i")) { blocks() }

    fun cacheSize() = cache.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    fun clearCache() { cache.listFiles()?.forEach { it.deleteRecursively() } }

    /** Forgets the articles that were read longest ago, but never the one in [current]. */
    @Synchronized
    private fun trim(current: File) {
        var size = cacheSize()
        if (size <= limit) return
        for (folder in cache.listFiles().orEmpty().sortedBy { it.lastModified() }) {
            if (folder == current) continue
            size -= folder.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
            folder.deleteRecursively()
            if (size <= limit * 9 / 10) return
        }
    }
}

/** What was read and what is saved, the newest first. */
class Shelf(var history: List<Key> = emptyList(), var saved: List<Key> = emptyList()) {
    fun read(key: Key) { history = (listOf(key) + (history - key)).take(KEPT) }

    /** "1", the version, then a line for each. */
    fun encode() = (listOf("1") + history.map { "h${it.lang}\t${it.title}" } + saved.map { "s${it.lang}\t${it.title}" }).joinToString("\n")

    companion object {
        fun decode(text: String): Shelf {
            val lines = text.split('\n').drop(1).filter { '\t' in it }
            fun of(kind: Char) = lines.filter { it[0] == kind }.map { Key(it.drop(1).substringBefore('\t'), it.substringAfter('\t')) }
            return Shelf(of('h'), of('s'))
        }
    }
}
