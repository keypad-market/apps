package io.github.djmcc34.porthole

import java.net.URLEncoder

object Address {
    private const val SEARCH = "https://www.google.com/search?q="

    /** What was typed, as an https address: a web address, or else a search. Null if nothing was typed. */
    fun toUrl(typed: String): String? {
        val text = typed.trim()
        if (text.isEmpty()) return null
        if (text.startsWith("https://", ignoreCase = true)) return text
        if (text.startsWith("http://", ignoreCase = true)) return "https://" + text.substring(7)
        val host = text.substringBefore('/').substringBefore('?')
        val site = ' ' !in text && '.' in host && !host.startsWith('.') && !host.endsWith('.')
        return if (site) "https://$text" else SEARCH + URLEncoder.encode(text, "UTF-8")
    }

    /** A link handed over by another app, as an https address. Null unless it is a web address. */
    fun fromLink(link: String?): String? =
        link?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }?.let(::toUrl)

    /** While typing: what it could mean, as what to show and where it goes. A bare name offers .com and .org. */
    fun suggestions(typed: String): List<Pair<String, String>> {
        val text = typed.trim()
        val url = toUrl(text) ?: return emptyList()
        val words = URLEncoder.encode(text, "UTF-8")
        val search = "Search: $text" to SEARCH + words
        // Google for everything, the user's choice: far quicker here than full DuckDuckGo.
        val media = listOf("Images" to "isch", "Videos" to "vid").map { (label, kind) ->
            "$label: $text" to "https://www.google.com/search?tbm=$kind&q=$words"
        }
        return when {
            text.none { it == ' ' || it == '.' || it == '/' || it == ':' } -> {
                val name = text.lowercase() // the keypad may give a capital
                listOf("$name.com" to "https://$name.com", "$name.org" to "https://$name.org", search)
            }
            url == search.second -> listOf(search)
            else -> listOf(text to url, search)
        } + media
    }

    fun host(url: String): String =
        url.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').lowercase()

    /** The name a "stay signed in" choice is kept under: the host without www. or m. Null if it isn't a site. */
    fun site(url: String): String? {
        val host = host(url)
        if ('.' !in host) return null
        val short = host.removePrefix("www.").removePrefix("m.")
        return if ('.' in short) short else host
    }

    /** Whether a cookie stored for [cookieHost] belongs to one of [sites]. */
    fun keeps(cookieHost: String, sites: Set<String>): Boolean {
        val host = cookieHost.removePrefix(".").lowercase()
        // A leading dot is shared down to subdomains, so a site is also sent its parent's (en. gets .wikipedia.org).
        val shared = cookieHost.startsWith(".")
        return sites.any { host == it || host.endsWith(".$it") || (shared && it.endsWith(".$host")) }
    }
}
