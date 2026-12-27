package io.github.djmcc34.tinypoet

data class Poem(val title: String, val text: String)

/** "THE SEA" becomes "The Sea"; small words stay small except at the start. */
fun titleCase(s: String) = s.lowercase().split(' ').filter { it.isNotEmpty() }.mapIndexed { i, w ->
    if (i > 0 && w in setOf("a", "an", "the", "of", "and", "or", "in", "on", "to", "at", "by", "for")) w
    else w.replaceFirstChar { it.uppercase() }
}.joinToString(" ")

/** Saved poems, the newest first: "1", the version, then a line for each. */
object Shelf {
    private val ESCAPED = Regex("""\\(.)""")

    fun encode(poems: List<Poem>) = (listOf("1") + poems.map { p ->
        listOf(p.title, p.text).joinToString("\t") { it.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r") }
    }).joinToString("\n")

    /** Lines that can't be read are left out. */
    fun decode(text: String) = text.split('\n').drop(1).mapNotNull { line ->
        val f = line.split('\t').map { part ->
            part.replace(ESCAPED) { when (it.groupValues[1]) { "t" -> "\t"; "n" -> "\n"; "r" -> "\r"; else -> it.groupValues[1] } }
        }
        if (f.size < 2) null else Poem(f[0], f[1])
    }
}
