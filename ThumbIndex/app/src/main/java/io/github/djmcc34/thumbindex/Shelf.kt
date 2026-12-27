package io.github.djmcc34.thumbindex

const val KEPT = 100

/** Words that were looked up and favorites, the newest first. */
class Shelf(var history: List<String> = emptyList(), var favorites: List<String> = emptyList()) {
    fun add(word: String) { history = (listOf(word) + (history - word)).take(KEPT) }

    fun toggle(word: String) { favorites = if (word in favorites) favorites - word else listOf(word) + favorites }

    /** "1", the version, then a line for each. */
    fun encode() = (listOf("1") + history.map { "h$it" } + favorites.map { "f$it" }).joinToString("\n")

    companion object {
        fun decode(text: String): Shelf {
            val lines = text.split('\n').drop(1).filter { it.length > 1 }
            fun of(kind: Char) = lines.filter { it[0] == kind }.map { it.drop(1) }
            return Shelf(of('h'), of('f'))
        }
    }
}
