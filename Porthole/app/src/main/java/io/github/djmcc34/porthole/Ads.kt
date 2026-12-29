package io.github.djmcc34.porthole

/** Known ad addresses, from the AdAway list in assets/ads.txt (CC BY 3.0). */
object Ads {
    fun parse(lines: Sequence<String>): Set<String> =
        lines.filter { it.startsWith("127.0.0.1 ") }.map { it.substringAfter(' ').trim().lowercase() }.toHashSet()

    /** Listed itself, or under a listed name. */
    fun blocked(host: String, ads: Set<String>): Boolean {
        var name = host.lowercase()
        while ('.' in name) {
            if (name in ads) return true
            name = name.substringAfter('.')
        }
        return false
    }
}
