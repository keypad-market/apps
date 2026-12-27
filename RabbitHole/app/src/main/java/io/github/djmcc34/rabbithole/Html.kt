package io.github.djmcc34.rabbithole

private val VOID = setOf("br", "img", "hr", "link", "meta", "wbr", "input", "source", "track", "col", "area", "base", "embed", "param")
private val RAW = setOf("style", "script")

/** A piece of a page: an element with its children, or a text ([tag] is empty). */
class Node(val tag: String, private val attributes: String, val text: String = "") {
    val children = ArrayList<Node>(0)

    /** MediaWiki always writes name="value", and a quote inside a value as an entity. */
    fun attr(name: String): String? {
        val at = attributes.indexOf(" $name=\"")
        if (at < 0) return null
        val from = at + name.length + 3
        val end = attributes.indexOf('"', from)
        return if (end < 0) null else unescape(attributes.substring(from, end))
    }

    val classes by lazy(LazyThreadSafetyMode.NONE) { attr("class")?.split(' ')?.filter { it.isNotEmpty() } ?: emptyList() }

    fun find(wanted: (Node) -> Boolean): Node? {
        for (c in children) {
            if (wanted(c)) return c
            c.find(wanted)?.let { return it }
        }
        return null
    }
}

/** MediaWiki's pages are tidy, so this only has to survive wrong ones, not to repair them like a browser. */
fun parseHtml(html: String): Node {
    val root = Node("", "")
    val open = ArrayList<Node>()
    open += root
    var at = 0
    while (at < html.length) {
        val tagAt = html.indexOf('<', at).let { if (it < 0) html.length else it }
        if (tagAt > at) open.last().children += Node("", "", unescape(html.substring(at, tagAt)))
        if (tagAt == html.length) break
        if (html.startsWith("<!--", tagAt)) {
            at = html.indexOf("-->", tagAt + 4).let { if (it < 0) html.length else it + 3 }
            continue
        }
        var end = tagAt + 1
        var quoted = false
        while (end < html.length && (quoted || html[end] != '>')) if (html[end++] == '"') quoted = !quoted
        if (end >= html.length) break
        at = end + 1
        val closing = html[tagAt + 1] == '/'
        val nameFrom = tagAt + if (closing) 2 else 1
        var nameEnd = nameFrom
        while (nameEnd < end && !html[nameEnd].isWhitespace() && html[nameEnd] != '/') nameEnd++
        val name = html.substring(nameFrom, nameEnd).lowercase()
        if (closing) {
            val i = open.indexOfLast { it.tag == name }
            if (i > 0) while (open.size > i) open.removeAt(open.lastIndex)
            continue
        }
        if (name in RAW) {
            at = html.indexOf("</$name", at, true).let { if (it < 0) html.length else html.indexOf('>', it).let { e -> if (e < 0) html.length else e + 1 } }
            continue
        }
        val node = Node(name, html.substring(nameEnd, end))
        open.last().children += node
        if (name !in VOID && html[end - 1] != '/' && open.size < 200) open += node
    }
    return root
}

private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00a0", "ndash" to "–", "mdash" to "—",
    "thinsp" to "\u2009", "hellip" to "…", "minus" to "−", "times" to "×", "zwnj" to "\u200c", "zwj" to "\u200d", "lrm" to "\u200e", "rlm" to "\u200f")

fun unescape(s: String): String {
    var amp = s.indexOf('&')
    if (amp < 0) return s
    val out = StringBuilder(s.length)
    var at = 0
    while (amp >= 0) {
        out.append(s, at, amp)
        at = amp
        val end = s.indexOf(';', amp)
        if (end in amp + 2..amp + 10) {
            val name = s.substring(amp + 1, end)
            val code = if (name[0] != '#') null else if (name[1] == 'x' || name[1] == 'X') name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull()
            val found = NAMED[name] ?: code?.takeIf { it in 1..0x10ffff }?.let { String(Character.toChars(it)) }
            if (found != null) {
                out.append(found)
                at = end + 1
            }
        }
        if (at == amp) {
            out.append('&')
            at++
        }
        amp = s.indexOf('&', at)
    }
    return out.append(s, at, s.length).toString()
}
