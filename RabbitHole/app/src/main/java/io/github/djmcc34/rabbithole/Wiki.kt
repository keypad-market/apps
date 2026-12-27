package io.github.djmcc34.rabbithole

import java.net.URLEncoder

class Language(val code: String, val english: String, val own: String, val rightToLeft: Boolean)

fun readLanguages(text: String) = text.lines().filter { it.isNotEmpty() }.map { line -> line.split('\t').let { Language(it[0], it[1], it[2], it[3] == "rtl") } }

/** A line of the contents. [part] is where it is in the article. */
class Entry(val level: Int, val title: String, val anchor: String, val part: Int)

/** A part of an article with a big heading, the unit that is loaded. [section] is Wikipedia's number for it; the lead is "0". */
class Part(val section: String, val title: String, val blocks: List<Block>?)

/** [time] is when it was loaded. The parts' blocks arrive later, with [with]. */
class Article(val lang: String, val title: String, val revision: Long, val time: Long, val contents: List<Entry>, val parts: List<Part>) {
    fun with(i: Int, blocks: List<Block>) = Article(lang, title, revision, time, contents, parts.mapIndexed { j, p -> if (i == j) Part(p.section, p.title, blocks) else p })
}

class Found(val title: String, val about: String)

class Missing : java.io.IOException()
class Busy(val seconds: Int) : java.io.IOException()

// === SECTION: Questions ===

private fun code(s: String) = URLEncoder.encode(s, "UTF-8")
private const val PARSE = "/w/api.php?format=json&formatversion=2&action=parse&disablelimitreport=1&disableeditsection=1"

fun site(lang: String) = "https://$lang.wikipedia.org"
fun headUrl(lang: String, title: String) = "${site(lang)}$PARSE&redirects=1&prop=tocdata%7Crevid&page=${code(title)}"
fun leadUrl(lang: String, title: String) = "${site(lang)}$PARSE&redirects=1&prop=text&section=0&page=${code(title)}"

/** By its revision, so that all parts are of the same version. */
fun partUrl(article: Article, i: Int) = "${site(article.lang)}$PARSE&prop=text&section=${code(article.parts[i].section)}&oldid=${article.revision}"
fun wholeUrl(lang: String, title: String) = "${site(lang)}$PARSE&redirects=1&prop=text%7Ctocdata%7Crevid&page=${code(title)}"
fun titlesUrl(lang: String, text: String) = "${site(lang)}/w/rest.php/v1/search/title?limit=12&q=${code(text)}"
fun textsUrl(lang: String, text: String) = "${site(lang)}/w/rest.php/v1/search/page?limit=20&q=${code(text)}"
fun randomUrl(lang: String) = "${site(lang)}/w/api.php?format=json&formatversion=2&action=query&list=random&rnnamespace=0&rnlimit=1"
fun webAddress(lang: String, title: String) = "${site(lang)}/wiki/" + code(title.replace(' ', '_')).replace("%2F", "/").replace("%3A", ":").replace("%2C", ",").replace("%28", "(").replace("%29", ")")

// === SECTION: Answers ===

private fun map(x: Any?) = x as? Map<*, *> ?: throw BadAnswer("no object")
private fun list(x: Any?) = x as? List<*> ?: emptyList<Any?>()

private fun parsed(answer: String): Map<*, *> {
    val all = map(parseJson(answer))
    val error = all["error"] as? Map<*, *> ?: return map(all["parse"])
    throw when (val code = error["code"]) {
        "missingtitle", "invalidtitle", "pagecannotexist", "nosuchrevid", "nosuchpageid", "missingcontent-title" -> Missing()
        "ratelimited", "maxlag", "readonly" -> Busy(10)
        else -> BadAnswer("$code")
    }
}

private class Heading(val index: String, val level: Int, val title: String, val anchor: String)

private fun headings(parse: Map<*, *>) = list((parse["tocdata"] as? Map<*, *>)?.get("sections")).map(::map).map {
    Heading(it["index"] as? String ?: "", (it["tocLevel"] as? Double)?.toInt() ?: 1, plainText(it["line"] as? String ?: ""), it["anchor"] as? String ?: "")
}

fun readHead(lang: String, answer: String, time: Long): Article {
    val parse = parsed(answer)
    val parts = arrayListOf(Part("0", "", null))
    val contents = headings(parse).map { h ->
        // A number such as T-1 is a heading inside a template. It comes along with the part before it.
        if (h.level == 1 && h.index.toIntOrNull() != null) parts += Part(h.index, h.title, null)
        Entry(h.level, h.title, h.anchor, parts.lastIndex)
    }
    return Article(lang, parse["title"] as? String ?: throw BadAnswer("no title"), (parse["revid"] as? Double)?.toLong() ?: 0, time, contents, parts)
}

fun readPart(answer: String): List<Block> = parseArticle(parsed(answer)["text"] as? String ?: throw BadAnswer("no text"))

/** A whole article at once, for saving it. */
fun readWhole(lang: String, answer: String, time: Long): Article {
    val parse = parsed(answer)
    val headings = headings(parse)
    val top = headings.filter { it.level == 1 }.map { it.anchor }.toSet()
    val pieces = parsePieces(parse["text"] as? String ?: throw BadAnswer("no text"), top)
    val parts = pieces.mapIndexed { i, blocks -> Part("$i", if (i == 0) "" else blocks.first().text, blocks) }
    var part = 0
    val contents = headings.map { h ->
        val found = pieces.indexOfFirst { it.firstOrNull()?.target == h.anchor }
        if (h.level == 1 && found > 0) part = found
        Entry(h.level, h.title, h.anchor, part)
    }
    return Article(lang, parse["title"] as? String ?: throw BadAnswer("no title"), (parse["revid"] as? Double)?.toLong() ?: 0, time, contents, parts)
}

fun readFound(answer: String): List<Found> = list(map(parseJson(answer))["pages"]).map(::map).map {
    Found(it["title"] as? String ?: throw BadAnswer("no title"), it["description"] as? String ?: "")
}

fun readRandom(answer: String): String = map(list(map(map(parseJson(answer))["query"])["random"]).firstOrNull())["title"] as? String ?: throw BadAnswer("no title")
