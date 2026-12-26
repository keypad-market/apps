package io.github.djmcc34.translate

/** A translation between English and the language [code]. [toIt]: the source is English. */
data class Saved(val code: String, val toIt: Boolean, val source: String, val result: String, val favorite: Boolean = false)

const val KEPT = 100

/** History and favorites, the newest first. Favorites stay until they are deleted; of the others the newest [KEPT]. */
class Shelf(var all: List<Saved> = emptyList()) {
    val favorites get() = all.filter { it.favorite }

    private fun find(s: Saved) = all.find { it.code == s.code && it.toIt == s.toIt && it.source == s.source }

    fun isFavorite(s: Saved) = find(s)?.favorite == true

    /** The same text again moves to the front and stays a favorite. */
    fun add(s: Saved) {
        val old = find(s)
        var others = 0
        all = (listOf(s.copy(favorite = s.favorite || old?.favorite == true)) + (all - setOfNotNull(old))).filter { it.favorite || ++others <= KEPT }
    }

    fun toggle(s: Saved) {
        val old = find(s) ?: return add(s.copy(favorite = true))
        all = all.map { if (it === old) it.copy(favorite = !it.favorite) else it }
    }

    fun remove(s: Saved) { all = all - setOfNotNull(find(s)) }

    fun clearHistory() { all = favorites }

    /** "1", the version, then a line for each. */
    fun encode() = (listOf("1") + all.map { s ->
        listOf(s.code, if (s.toIt) TO else FROM, if (s.favorite) "*" else "", s.source, s.result).joinToString("\t") {
            it.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")
        }
    }).joinToString("\n")

    companion object {
        private val ESCAPED = Regex("""\\(.)""")

        /** Lines that can't be read are left out. */
        fun decode(text: String) = Shelf(text.split('\n').drop(1).mapNotNull { line ->
            val f = line.split('\t').map { part ->
                part.replace(ESCAPED) { when (it.groupValues[1]) { "t" -> "\t"; "n" -> "\n"; "r" -> "\r"; else -> it.groupValues[1] } }
            }
            if (f.size < 5) null else Saved(f[0], f[1] == TO, f[3], f[4], f[2] == "*")
        })
    }
}
