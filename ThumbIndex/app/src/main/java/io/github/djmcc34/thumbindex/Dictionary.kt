package io.github.djmcc34.thumbindex

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

private val MARKS = Regex("\\p{Mn}+")
private val INSIDE = Regex("['’.]")
private val OTHER = Regex("[^a-z0-9]+")

/** What is compared while typing. tools/make_dictionary.py has the same function. */
fun fold(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
    .replace(MARKS, "").replace(INSIDE, "").replace(OTHER, " ").trim()

/** One word. [rank] is how common it is, 0 to 255; rude words have 0, so that they are never suggested first. */
data class Entry(val number: Int, val word: String, val rank: Int)

enum class Match { STARTS, BASE_FORM, SPELLING }

class Hit(val entry: Entry, val match: Match)

class Sense(val definition: String, val examples: List<String>, val synonyms: List<String>, val antonyms: List<String>, val similar: List<String>)

class Part(val name: String, val senses: List<Sense>)

/** [bases]: the words that this one is a form of. */
class Article(val bases: List<String>, val parts: List<Part>)

/**
 * Reads assets/dictionary.bin, whose format is described in tools/make_dictionary.py. Only the pages that are looked at are ever in memory.
 * Safe to use from several threads.
 */
class Dictionary(file: ByteBuffer) {
    private val data = file.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    val size: Int
    private val blocks: Int
    private val articleBlocks: Int
    private val days: Int
    private val wordsAt: Int
    private val articlesAt: Int
    private val daysAt: Int
    private val articleIndexAt: Int

    init {
        require(data.getInt(0) == 0x58444954 && data.getInt(4) == 1) { "not a dictionary" }
        size = data.getInt(8)
        blocks = data.getInt(12)
        articleBlocks = data.getInt(16)
        days = data.getInt(20)
        wordsAt = data.getInt(24)
        articlesAt = data.getInt(28)
        daysAt = data.getInt(32)
        articleIndexAt = INDEX + 4 * (blocks + 1)
    }

    private fun bytes(from: Int, to: Int) = ByteArray(to - from).also { data.duplicate().apply { position(from) }.get(it) }

    private fun wordBlock(block: Int) =
        bytes(wordsAt + data.getInt(INDEX + 4 * block), wordsAt + data.getInt(INDEX + 4 * block + 4))

    // === SECTION: Walking through the words ===

    /** Where a walk through the words is. The word itself is in the first [length] bytes of [key]. */
    private inner class Walk(startBlock: Int) {
        private var block = startBlock
        private var bytes = wordBlock(block)
        private var at = 0
        private var shownAt = 0
        private var shownLength = 0
        val key = ByteArray(256)
        var length = 0
        /** How many letters are the same as in the word before. */
        var shared = 0
        var number = startBlock * PER_BLOCK - 1
        var rank = 0

        fun next(): Boolean {
            if (at == bytes.size) {
                if (++block >= blocks) return false
                bytes = wordBlock(block)
                at = 0
            }
            val before = length
            shared = bytes[at].toInt() and 255
            val more = bytes[at + 1].toInt() and 255
            at += 2
            var same = 0
            // The first word of a block is written in full.
            if (shared == 0) while (same < minOf(before, more) && key[same] == bytes[at + same]) same++
            System.arraycopy(bytes, at, key, shared, more)
            shared = maxOf(shared, same)
            length = (if (same > 0) 0 else shared) + more
            at += more
            rank = bytes[at].toInt() and 255
            shownLength = bytes[at + 1].toInt() and 255
            shownAt = at + 2
            at = shownAt + shownLength
            number++
            return true
        }

        fun entry() = Entry(number, if (shownLength == 0) String(key, 0, length) else String(bytes, shownAt, shownLength), rank)

        /** Compared to [other]: below 0, 0 when equal or, with [prefix], when it starts with it, or above 0. */
        fun compare(other: ByteArray, prefix: Boolean): Int {
            for (i in 0 until minOf(length, other.size)) if (key[i] != other[i]) return key[i] - other[i]
            return if (prefix && length > other.size) 0 else length - other.size
        }
    }

    /** From the block in which [key], or the first word after it, can be found. */
    private fun walkTo(key: ByteArray): Walk {
        var low = 0
        var high = blocks - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (Walk(middle).run { next(); compare(key, false) } < 0) low = middle else high = middle - 1
        }
        return Walk(low)
    }

    fun entry(number: Int): Entry = Walk(number / PER_BLOCK).run {
        while (this.number < number) next()
        entry()
    }

    // === SECTION: Looking up ===

    /** All words that are written like this, but for capitals, accents and punctuation. The same spelling first, then the most common. */
    fun find(text: String): List<Entry> {
        val key = fold(text).toByteArray()
        if (key.isEmpty()) return emptyList()
        val walk = walkTo(key)
        val found = mutableListOf<Entry>()
        while (walk.next()) {
            val order = walk.compare(key, false)
            if (order == 0) found += walk.entry()
            if (order > 0) break
        }
        return found.sortedBy { it.word != text }
    }

    /** The word itself, or else what it is a form of. A name doesn't hide that: elephants are not the team Elephants. */
    fun lookUp(text: String): List<Entry> {
        val same = find(text)
        val plain = text == text.lowercase()
        return if (same.any { !plain || it.isPlain }) same else bases(text) + same
    }

    private val Entry.isPlain get() = word == word.lowercase()

    private fun bases(text: String) = baseForms(fold(text)).mapNotNull { base -> find(base).firstOrNull { it.isPlain } }

    /** For the search box: what starts with this, then base forms, then likely misspellings. */
    fun suggest(text: String): List<Hit> {
        val key = fold(text)
        if (key.isEmpty()) return emptyList()
        val bytes = key.toByteArray()
        val walk = walkTo(bytes)
        var exact = false
        // Sorted as numbers: the same length first, then the most common ones.
        var found = LongArray(256)
        var count = 0
        while (walk.next()) {
            val order = walk.compare(bytes, true)
            if (order > 0) break
            if (order < 0) continue
            val same = walk.length == bytes.size
            if (same && !exact) exact = walk.entry().isPlain
            if (count == found.size) found = found.copyOf(2 * count)
            found[count++] = ((if (same) 0L else 1L) shl 48) or ((255L - walk.rank) shl 32) or walk.number.toLong()
        }
        found.sort(0, count)
        val hits = List(minOf(count, SUGGESTIONS)) { Hit(entry(found[it].toInt()), Match.STARTS) }.toMutableList()
        if (!exact) hits.addAll(0, bases(key).map { Hit(it, Match.BASE_FORM) })
        if (!exact && hits.size < ENOUGH && key.length >= 3) {
            val known = hits.map { it.entry.number }.toSet()
            hits += correct(key).filter { it.number !in known }.map { Hit(it, Match.SPELLING) }
        }
        return hits.distinctBy { it.entry.number }
    }

    /**
     * The most likely words for a misspelled one: at most two letters wrong, missing, extra or swapped, one in short words.
     * As the words are sorted, most of the table for one word still holds for the next.
     */
    fun correct(key: String, most: Int = 8): List<Entry> {
        val typed = key.toByteArray()
        val n = typed.size
        val allowed = if (n <= 4) 1 else 2
        val table = Array(257) { IntArray(n + 1) }
        for (j in 0..n) table[0][j] = j
        var valid = 0 // rows of the table that belong to the word before
        var dead = Int.MAX_VALUE // from this row on, it can only get worse
        val best = sortedSetOf<Triple<Int, Int, Entry>>(compareBy({ it.first }, { it.second }))
        val walk = Walk(0)
        while (walk.next()) {
            valid = minOf(valid, walk.shared)
            if (dead <= valid) continue
            dead = Int.MAX_VALUE
            if (walk.length > n + allowed && valid >= n + allowed) continue
            val until = minOf(walk.length, n + allowed + 1)
            for (i in valid + 1..until) {
                val c = walk.key[i - 1]
                val above = table[i - 1]
                val row = table[i]
                row[0] = i
                var least = i
                for (j in 1..n) {
                    var d = minOf(above[j] + 1, row[j - 1] + 1, above[j - 1] + if (typed[j - 1] == c) 0 else 1)
                    if (i > 1 && j > 1 && typed[j - 2] == c && typed[j - 1] == walk.key[i - 2]) d = minOf(d, table[i - 2][j - 2] + 1)
                    row[j] = d
                    if (d < least) least = d
                }
                valid = i
                // One more row, because swapped letters look two rows back.
                if (least > allowed + 1) {
                    dead = i
                    break
                }
            }
            if (dead != Int.MAX_VALUE || walk.length > until || walk.rank == 0) continue
            val distance = table[walk.length][n]
            if (distance > allowed) continue
            // People seldom get the first letter wrong, and mean a common word more often than a rare one.
            val cost = 80 * distance + (if (walk.key[0] == typed[0]) 0 else 40) - walk.rank / 2
            if (best.size < most || cost < best.last().first) {
                best += Triple(cost, walk.number, walk.entry())
                if (best.size > most) best.pollLast()
            }
        }
        return best.map { it.third }
    }

    // === SECTION: Articles ===

    fun article(number: Int): Article {
        var low = 0
        var high = articleBlocks - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (data.getInt(articleIndexAt + 8 * middle) <= number) low = middle else high = middle - 1
        }
        val at = articleIndexAt + 8 * low
        val packed = bytes(articlesAt + data.getInt(at + 4), articlesAt + data.getInt(at + 12))
        val inflater = Inflater(true)
        // One more byte, as Inflater asks for without a zlib header.
        val block = try { InflaterInputStream(ByteArrayInputStream(packed + 0), inflater).readBytes() } finally { inflater.end() }
        var start = 0
        repeat(number - data.getInt(at)) { start = block.indexOfZero(start) + 1 }
        return parseArticle(String(block, start, block.indexOfZero(start) - start))
    }

    private fun ByteArray.indexOfZero(from: Int): Int {
        var i = from
        while (this[i] != 0.toByte()) i++
        return i
    }

    /** The word of a day, counted from any day. The list is in a random order and starts again after three years. */
    fun daily(day: Long) = entry(data.getInt(daysAt + 4 * Math.floorMod(day, days)))

    val dailyWords get() = days

    private companion object {
        const val INDEX = 36
        const val PER_BLOCK = 64
        const val SUGGESTIONS = 40
        const val ENOUGH = 6
    }
}

fun parseArticle(text: String): Article {
    val bases = mutableListOf<String>()
    val parts = mutableListOf<Pair<String, MutableList<MutableMap<Char, MutableList<String>>>>>()
    for (line in text.split('\n')) {
        val rest = line.drop(1)
        when (val kind = line.firstOrNull()) {
            null -> Unit
            'F' -> bases += rest
            'P' -> parts += rest to mutableListOf()
            'D' -> parts.last().second += mutableMapOf('D' to mutableListOf(rest))
            'E' -> parts.last().second.last().getOrPut(kind) { mutableListOf() } += rest
            else -> parts.last().second.last()[kind] = rest.split('|').toMutableList()
        }
    }
    return Article(bases, parts.map { (name, senses) ->
        Part(name, senses.map { s ->
            fun of(kind: Char): List<String> = s[kind] ?: emptyList()
            Sense(of('D').single(), of('E'), of('S'), of('A'), of('N'))
        })
    })
}

/** What a regular form can come from; most of these don't exist. Irregular ones, such as ran, are in the dictionary. */
fun baseForms(word: String): List<String> = buildList {
    fun ending(end: String, vararg instead: String) {
        if (word.endsWith(end) && word.length - end.length >= 2) instead.forEach { add(word.dropLast(end.length) + it) }
    }
    ending("ies", "y", "ie")
    ending("ves", "f", "fe")
    ending("es", "e", "")
    if (!word.endsWith("ss")) ending("s", "")
    for (end in listOf("ed", "ing", "er", "est")) {
        if (!word.endsWith(end)) continue
        val stem = word.dropLast(end.length)
        if (stem.length < 2) continue
        if (stem.length > 2 && stem.last() == stem[stem.length - 2]) add(stem.dropLast(1)) // stopped
        if (end != "ing" && stem.endsWith("i")) add(stem.dropLast(1) + "y") // tried, happier
        if (end == "ing" && stem.endsWith("y")) add(stem.dropLast(1) + "ie") // lying
        add(stem)
        add(stem + "e")
    }
}.distinct()
