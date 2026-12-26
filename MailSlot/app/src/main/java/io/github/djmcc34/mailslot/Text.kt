package io.github.djmcc34.mailslot

import java.net.IDN
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a message is made of on the screen, from top to bottom. */
sealed class Block
data class Words(val text: String) : Block()
data class Link(val label: String, val url: String) : Block()

/** [path] is the attachment's place in the message, such as "2.1", to find it again on the server. */
data class FileInfo(val name: String, val size: Long, val path: String) : Block()

/** Not shown: what a reply needs to know about the message. [replyTo] has commas between addresses. */
data class Origin(val id: String, val references: String, val replyTo: String) : Block()

/** The message goes on, but is too long to show. */
data object Cut : Block()

/** Longer text than this isn't shown: it would take many minutes to scroll through. */
const val MAX_SHOWN = 60_000

private val WINDOWS_1252: Charset = Charset.forName("windows-1252")

/** One line without control characters or characters that turn the reading direction around. */
fun oneLine(s: String?): String = Cleaner().apply { s?.forEach { add(if (it == '\n') ' ' else it) } }.toString().trim()

/** Mail often has raw UTF-8 in its headers, which is then read as Latin-1: "Ã©" for "é". */
fun repair(s: String): String {
    if (s.none { it.code in 0x80..0xFF } || s.any { it.code > 0xFF }) return s
    return strictUtf8(s.toByteArray(Charsets.ISO_8859_1)) ?: s
}

private fun strictUtf8(bytes: ByteArray): String? = try {
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
} catch (_: CharacterCodingException) {
    null
}

private val META_CHARSET = Regex("<meta[^>]{0,200}charset\\s*=\\s*[\"']?([\\w-]+)", RegexOption.IGNORE_CASE)

fun decodeText(bytes: ByteArray, declared: String?, html: Boolean): String {
    val name = declared ?: if (html) {
        META_CHARSET.find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1))?.groupValues?.get(1)
    } else null
    val charset = try {
        name?.let { Charset.forName(it) }
    } catch (_: IllegalArgumentException) {
        null
    }
    // Text marked as ASCII or Latin-1 is often something else.
    if (charset == null || charset == Charsets.US_ASCII) return strictUtf8(bytes) ?: String(bytes, WINDOWS_1252)
    return String(bytes, if (charset == Charsets.ISO_8859_1) WINDOWS_1252 else charset)
}

/** Collects text, dropping what can't be seen and more than one space or empty line in a row. */
private class Cleaner(private val keepSpaces: Boolean = false) {
    private val out = StringBuilder()
    val size get() = out.length

    fun add(c: Char) {
        val space = out.isEmpty() || out.last().isWhitespace()
        when {
            c == '\n' -> newLines(if (out.endsWith("\n")) 2 else 1)
            c == '\t' || c == '\u00A0' || c.isWhitespace() -> if (!space || (keepSpaces && !out.endsWith("\n"))) out.append(' ')
            // Joiners matter inside words and emoji; newsletters also use hundreds as filler.
            c == '\u200C' || c == '\u200D' -> if (!space) out.append(c)
            c.isISOControl() || c == '\u00AD' || c == '\u034F' || c == '\uFEFF' || c == '\u200B' ||
                c in '\u202A'..'\u202E' || c in '\u2060'..'\u2069' -> Unit
            else -> out.append(c)
        }
    }

    fun newLines(count: Int) {
        while (out.isNotEmpty() && out.last() == ' ') out.setLength(out.length - 1)
        if (out.isEmpty()) return
        var have = 0
        while (have < out.length && out[out.length - 1 - have] == '\n') have++
        repeat(minOf(count, 2) - have) { out.append('\n') }
    }

    fun clear() = out.setLength(0)
    override fun toString() = out.toString()
}

private class Blocks {
    val list = ArrayList<Block>()
    val words = Cleaner()
    private var length = 0

    fun flush() {
        val text = words.toString().trim()
        words.clear()
        // A full stop or a bar between two links isn't worth a line.
        if (text.isEmpty() || (list.isNotEmpty() && text.all { it in " \n.,;:|·•-–—()[]>/\\*_" })) return
        length += text.length
        list.add(Words(text))
    }

    fun link(label: String, url: String) {
        flush()
        val before = list.lastOrNull() as? Link
        if (before?.url == url) {
            if (before.label.isNotEmpty() && (label.isEmpty() || label == before.label)) return
            if (before.label.isEmpty()) list.removeAt(list.lastIndex)
        }
        length += label.length
        list.add(Link(label, url))
    }

    fun full() = length > MAX_SHOWN || words.size > MAX_SHOWN
}

// Lazy matching isn't needed: neither class can run past the end of the address.
private val URL = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)

fun plainToBlocks(text: String): List<Block> {
    val blocks = Blocks()
    val joined = joinLines(text.take(MAX_SHOWN).replace("\r\n", "\n").replace('\r', '\n'))
    var from = 0
    for (m in URL.findAll(joined)) {
        var url = m.value.trimEnd('.', ',', ';', ':', '!', '?', '\'', '*', '>')
        if ('(' !in url) url = url.trimEnd(')', ']')
        joined.substring(from, m.range.first).trimEnd('<', '(', '[').forEach(blocks.words::add)
        blocks.link("", url)
        from = m.range.first + url.length
        while (from < joined.length && joined[from] in ".,;:!?)]>'*") from++
    }
    joined.substring(from).forEach(blocks.words::add)
    blocks.flush()
    if (text.length > MAX_SHOWN) blocks.list.add(Cut)
    return blocks.list
}

/** Undoes line breaks at 60 to 80 characters, which look ragged on a screen of 30. */
private fun joinLines(text: String): String {
    val lines = text.split('\n')
    return buildString(text.length) {
        lines.forEachIndexed { i, line ->
            append(line)
            val next = lines.getOrNull(i + 1) ?: return@forEachIndexed
            val wrapped = line.length in 60..80 && !line.startsWith(">") && next.firstOrNull()?.isLetterOrDigit() == true
            append(if (wrapped) ' ' else '\n')
        }
    }
}

private val ATTRIBUTE = Regex("([\\w:-]+)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s\"'>]+)")
private val HIDDEN = setOf("script", "style", "title", "template", "svg", "object", "select")
private val PARAGRAPHS = setOf("p", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "blockquote", "hr", "pre")
private val LINES = setOf("br", "div", "tr", "table", "li", "section", "article", "header", "footer", "dt", "dd", "center")
private val VOID = setOf("br", "hr", "img", "input", "meta", "link", "area", "col", "wbr", "source", "base")

/** Shows HTML as text. Nothing is loaded and nothing runs: pictures become their description. */
fun htmlToBlocks(html: String): List<Block> {
    val blocks = Blocks()
    val label = Cleaner()
    var href: String? = null
    var pre = false
    var tagsEnded = false // a "<" without ">" up to the end; looking again each time would take forever
    val unclosed = HashSet<String>()
    var i = 0

    fun text(s: String) = s.forEach { (if (href != null) label else blocks.words).add(if (it == '\n' && !pre) ' ' else it) }
    fun endLink() {
        val url = href ?: return
        href = null
        val name = label.toString().replace('\n', ' ').trim()
        label.clear()
        if (name.length > 120) {
            text(name)
            blocks.link("", url)
        } else blocks.link(name, url)
    }

    while (i < html.length && !blocks.full()) {
        val lt = if (tagsEnded) -1 else html.indexOf('<', i)
        if (lt != i) {
            val end = if (lt < 0) html.length else lt
            // Entities are decoded piece by piece, so a huge message can stop early.
            val cut = minOf(end, i + MAX_SHOWN)
            text(decodeEntities(html.substring(i, cut)))
            i = cut
            continue
        }
        if (html.startsWith("<!--", i)) {
            val end = html.indexOf("-->", i + 4)
            i = if (end < 0) html.length else end + 3
            continue
        }
        val first = html.getOrNull(i + 1)
        if (first == null || !(first.isLetter() || first == '/' || first == '!' || first == '?')) {
            text("<")
            i++
            continue
        }
        val gt = tagEnd(html, i)
        if (gt < 0) {
            tagsEnded = true
            continue
        }
        val closing = first == '/'
        val nameStart = if (closing) i + 2 else i + 1
        var nameEnd = nameStart
        while (nameEnd < gt && html[nameEnd].isLetterOrDigit()) nameEnd++
        val name = html.substring(nameStart, nameEnd).lowercase(Locale.ROOT)
        val inside = html.substring(nameEnd, gt)
        i = gt + 1

        if (!closing && name !in VOID && name !in unclosed && (name in HIDDEN || isHidden(inside))) {
            val end = closingTag(html, i, name)
            if (end >= 0) i = end else unclosed.add(name)
            continue
        }
        when {
            name == "a" -> {
                endLink()
                if (!closing) href = attribute(inside, "href")?.trim()?.takeIf(::canOpen)
            }
            name == "img" -> {
                val alt = attribute(inside, "alt")
                if (!alt.isNullOrBlank()) text(" $alt ")
            }
            name == "pre" -> pre = !closing
            name == "td" || name == "th" -> text(" ")
        }
        val count = if (name in PARAGRAPHS) 2 else if (name in LINES) 1 else 0
        if (count > 0) {
            if (href != null) text(" ") else {
                if (name == "br" && !closing) blocks.words.add('\n') else blocks.words.newLines(count)
                if (name == "li" && !closing) text("- ")
            }
        }
    }
    endLink()
    blocks.flush()
    if (i < html.length) blocks.list.add(Cut)
    return blocks.list
}

fun canOpen(url: String) = listOf("http://", "https://", "mailto:").any { url.startsWith(it, ignoreCase = true) }

private fun isHidden(attributes: String): Boolean {
    if (!attributes.contains("display", ignoreCase = true)) return false
    val style = attribute(attributes, "style") ?: return false
    return style.filterNot { it.isWhitespace() }.contains("display:none", ignoreCase = true)
}

private fun attribute(inside: String, name: String): String? =
    ATTRIBUTE.findAll(inside).firstOrNull { it.groupValues[1].equals(name, ignoreCase = true) }
        ?.groupValues?.get(2)?.let { decodeEntities(it.trim('"', '\'')) }

/** The ">" that ends the tag at [start]; one inside a quoted value doesn't count. */
private fun tagEnd(html: String, start: Int): Int {
    var i = start + 1
    while (i < html.length) {
        val c = html[i]
        if (c == '>') return i
        if ((c == '"' || c == '\'') && html[i - 1] == '=') {
            i = html.indexOf(c, i + 1)
            if (i < 0) return -1
        }
        i++
    }
    return -1
}

/** Where the text goes on after the element [name] that was just opened, or -1 if it is never closed. */
private fun closingTag(html: String, start: Int, name: String): Int {
    var depth = 1
    var i = start
    while (true) {
        i = html.indexOf('<', i)
        if (i < 0) return -1
        val closing = html.startsWith("/", i + 1)
        val at = if (closing) i + 2 else i + 1
        if (html.startsWith(name, at, ignoreCase = true) && html.getOrNull(at + name.length)?.isLetterOrDigit() != true) {
            if (closing) depth-- else if (name !in HIDDEN) depth++
            if (depth == 0) return html.indexOf('>', i).let { if (it < 0) html.length else it + 1 }
        }
        i++
    }
}

private val ENTITY = Regex("&(#\\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8}\\d{0,2});?")
private val ENTITIES: Map<String, String> = buildMap {
    // The names of the characters 160 to 255, in order.
    ("nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute micro " +
        "para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil " +
        "Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave " +
        "Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml " +
        "igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute " +
        "thorn yuml").split(' ').forEachIndexed { i, name -> put(name, (160 + i).toChar().toString()) }
    putAll(
        mapOf(
            "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "hellip" to "…", "mdash" to "—",
            "ndash" to "–", "lsquo" to "‘", "rsquo" to "’", "sbquo" to "‚", "ldquo" to "“", "rdquo" to "”", "bdquo" to "„",
            "bull" to "•", "euro" to "€", "trade" to "™", "zwnj" to "\u200C", "zwj" to "\u200D", "ensp" to " ", "emsp" to " ",
            "thinsp" to " ", "larr" to "←", "rarr" to "→", "uarr" to "↑", "darr" to "↓", "check" to "✓", "hearts" to "♥",
            "oelig" to "œ", "OElig" to "Œ", "scaron" to "š", "Scaron" to "Š", "minus" to "−", "infin" to "∞", "star" to "☆",
        )
    )
}

private fun decodeEntities(s: String): String = if ('&' !in s) s else ENTITY.replace(s) { m ->
    val name = m.groupValues[1]
    if (name[0] != '#') return@replace (ENTITIES[name] ?: m.value)
    val code = if (name[1] == 'x' || name[1] == 'X') name.drop(2).toInt(16) else name.drop(1).toInt()
    when (code) {
        in 0x80..0x9F -> String(byteArrayOf(code.toByte()), WINDOWS_1252)
        in 1..0xD7FF, in 0xE000..0x10FFFF -> String(Character.toChars(code))
        else -> ""
    }
}

/** The part of an address that says whose site it is. Tricks such as "https://bank.com@evil.example" are seen through. */
fun goesTo(url: String): String {
    if (url.startsWith("mailto:", ignoreCase = true)) return oneLine(url.substring(7).substringBefore('?'))
    val host = url.substringAfter("://").trimStart('/', '\\').takeWhile { it !in "/\\?#" }.substringAfterLast('@').lowercase(Locale.ROOT)
    // Letters from other alphabets can look the same as ours; this form shows the difference.
    return try {
        if (host.all { it.code < 128 }) host else IDN.toASCII(host)
    } catch (_: IllegalArgumentException) {
        oneLine(host)
    }
}

fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
}

/** "9:41" today, "Thu" this week, "Dec 3" this year, else "12/3/25". */
fun shortDate(time: Long, now: Long, clock24: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
    if (time <= 0) return ""
    val at = Instant.ofEpochMilli(time).atZone(zone)
    val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = at.toLocalDate()
    val pattern = when {
        day == today -> if (clock24) "H:mm" else "h:mm a"
        day < today && day > today.minusDays(7) -> "EEE"
        day.year == today.year -> "MMM d"
        else -> "M/d/yy"
    }
    return at.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
}

fun longDate(time: Long, clock24: Boolean, zone: ZoneId = ZoneId.systemDefault()): String =
    if (time <= 0) "" else Instant.ofEpochMilli(time).atZone(zone)
        .format(DateTimeFormatter.ofPattern(if (clock24) "EEE, MMM d yyyy, H:mm" else "EEE, MMM d yyyy, h:mm a", Locale.US))
