package io.github.djmcc34.translate

import java.text.BreakIterator
import java.util.Locale

/** Written without spaces between sentences. */
private val CLOSE = setOf("zh", "ja", "th")

/** The models know single sentences: translates [text] one by one with [one] and keeps its lines. */
fun translateText(text: String, from: Locale, to: Locale, one: (String) -> String): String {
    val between = if (to.language in CLOSE) "" else " "
    return text.lines().joinToString("\n") { line -> sentences(line, from).joinToString(between) { one(it).trim() } }
}

fun sentences(line: String, locale: Locale): List<String> {
    val breaks = BreakIterator.getSentenceInstance(locale).apply { setText(line) }
    val found = ArrayList<String>()
    var start = breaks.first()
    while (true) {
        val end = breaks.next()
        if (end == BreakIterator.DONE) return found
        line.substring(start, end).trim().let { if (it.isNotEmpty()) found += it }
        start = end
    }
}
