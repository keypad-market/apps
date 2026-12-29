package io.github.djmcc34.porthole

data class Bookmark(val title: String, val url: String)

/** Saved as one line each, "address<tab>title", with no line break at the end. */
object Bookmarks {
    fun write(list: List<Bookmark>) =
        list.joinToString("\n") { it.url + "\t" + it.title.replace('\n', ' ').replace('\t', ' ') }

    fun read(text: String): List<Bookmark> = text.lines().mapNotNull {
        val url = it.substringBefore('\t')
        if (!url.startsWith("https://")) null else Bookmark(it.substringAfter('\t', url).ifEmpty { url }, url)
    }
}
