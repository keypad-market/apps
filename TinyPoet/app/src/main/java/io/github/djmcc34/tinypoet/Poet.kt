package io.github.djmcc34.tinypoet

import kotlin.math.exp
import kotlin.random.Random

const val TOP = 20 // only the 20 likeliest characters are ever picked: the rest is mostly noise
const val LONG = 450 // after this many characters the poem ends at the next stanza
const val LONGEST = 900

/** The index of one of the [top] likeliest logits, at random by their weight under [temperature]; never one in [banned]. */
fun sample(logits: FloatArray, temperature: Float, random: Random, banned: Set<Int> = emptySet(), top: Int = TOP): Int {
    val order = logits.indices.filter { it !in banned }.sortedByDescending { logits[it] }.take(top)
    if (order.isEmpty()) return logits.indices.maxByOrNull { logits[it] }!!
    val max = logits[order[0]]
    val weights = order.map { exp(((logits[it] - max) / temperature).toDouble()) }
    var r = random.nextDouble() * weights.sum()
    for ((i, w) in weights.withIndex()) {
        r -= w
        if (r < 0) return order[i]
    }
    return order.last()
}

/** Whole words and phrases from blocklist.txt; "*" there means the letter before it may repeat. */
class Filter(list: String) {
    private val words = list.lines().map { it.trim().lowercase() }.filter { it.isNotEmpty() && !it.startsWith("#") }
    // clean.py keeps only letters, spaces, - and ' in the list: none of them mean anything in a regex.
    private val pattern = Regex("(?<![a-z])(" + words.sortedByDescending { it.length }.joinToString("|") { it.replace("*", "+") } +
        ")(?![a-z])")

    fun blocked(text: String) = pattern.containsMatchIn(text.lowercase())

    /** Where a blocked word starts, if one ends just before the last character of [text]; otherwise -1. */
    fun endsBlocked(text: CharSequence): Int {
        val from = maxOf(0, text.length - 60)
        val tail = text.substring(from).lowercase()
        val end = tail.length - 1
        return pattern.findAll(tail).lastOrNull { it.range.last == end - 1 }?.let { from + it.range.first } ?: -1
    }
}

/** Writes with [model]. [show] gets the text after each new character, or after a filtered word was taken back. */
class Poet(private val model: Model, private val filter: Filter) {
    private var cacheStart = 0 // the cache holds text[cacheStart until cacheStart + model.position]

    /** Starts the cache again from the end of [text]: all of it if it fits, else its last quarter-context (2 lines or so),
     *  so that a full cache costs a third more work rather than twice as much. */
    private fun read(text: CharSequence): FloatArray {
        cacheStart = if (text.length <= model.context) 0 else text.length - model.context / 4
        model.position = 0
        var logits = model.logits
        for (i in cacheStart until text.length) logits = model.step(model.id(text[i]))
        return logits
    }

    /** Text after [prompt] up to the end of the poem, or of the line with [oneLine]. Stops early when [stop] is true. */
    fun write(prompt: String, temperature: Float, random: Random, oneLine: Boolean = false, stop: () -> Boolean = { false },
              show: (String) -> Unit = {}): String {
        val text = StringBuilder(prompt)
        var logits = read(text)
        val bans = HashMap<Int, MutableSet<Int>>()
        val end = model.id('#')
        while (!stop() && text.length - prompt.length < LONGEST) {
            val banned = bans[text.length].orEmpty() + if (oneLine || text.length - prompt.length < 80) setOf(end) else emptySet()
            val id = sample(logits, temperature, random, banned)
            if (id == end) break
            val c = model.chars[id]
            text.append(c)
            if (oneLine && c == '\n') break
            if (!c.isLetter()) {
                val start = filter.endsBlocked(text)
                if (start >= 0) {
                    bans.getOrPut(start) { HashSet() } += model.id(text[start])
                    text.setLength(start)
                    show(text.substring(prompt.length))
                    logits = if (start - 1 >= cacheStart) {
                        model.position = start - 1 - cacheStart
                        model.step(model.id(text[start - 1]))
                    } else read(text)
                    continue
                }
            }
            show(text.substring(prompt.length))
            if (text.length - prompt.length > LONG && text.endsWith("\n\n")) break
            logits = if (model.position == model.context) read(text) else model.step(id)
        }
        // Cut off mid-sentence at the longest length: go back to the last sentence
        val written = text.substring(prompt.length)
        val last = written.indexOfLast { it == '.' || it == '!' || it == '?' }
        return (if (written.length >= LONGEST && last > LONG) written.substring(0, last + 1) else written).trimEnd()
    }
}
