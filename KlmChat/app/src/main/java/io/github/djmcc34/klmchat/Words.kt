package io.github.djmcc34.klmchat

/** The text so far. A letter that is only half there is left out until the rest has come. */
fun whole(bytes: ByteArray) = String(bytes).trimEnd('\uFFFD')

/** A text without its Markdown signs, and the parts of it that are [bold]. */
class Styled(val text: String, val bold: List<IntRange>)

private val HEADING = Regex("""^#{1,6} +""")
private val BULLET = Regex("""^( *)[-*] +""")
private val RULE = Regex("""^ *(-{3,}|\*{3,})$""")

/** KLM writes **bold**, # headings, lists and lines. Also for a text that is still being written. */
fun styled(source: String): Styled {
    val out = StringBuilder()
    val bold = mutableListOf<IntRange>()
    var gap = false
    for (raw in source.split('\n')) {
        val line = raw.trimEnd()
        if (line.isEmpty() || RULE.matches(line)) {
            gap = true
            continue
        }
        if (out.isNotEmpty()) out.append(if (gap) "\n\n" else "\n")
        gap = false
        val heading = HEADING.containsMatchIn(line)
        // Every second part is between two pairs of stars; the last pair may not be closed yet.
        line.replace(HEADING, "").replace(BULLET, "$1\u2022 ").split("**").forEachIndexed { i, part ->
            if ((heading || i % 2 == 1) && part.isNotEmpty()) bold += out.length until out.length + part.length
            out.append(part)
        }
    }
    return Styled(out.toString(), bold)
}
