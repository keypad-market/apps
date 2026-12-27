package io.github.djmcc34.rabbithole

import java.net.URLDecoder
import java.text.Normalizer

/** A part of a text: b bold, i italic, m typewriter, ^ raised, _ lowered, or a link L to [target]. */
class Span(val start: Int, val end: Int, val kind: Char, val target: String = "")

/**
 * A paragraph or something else that is drawn below the last one.
 * P paragraph, indented [level] steps; L list item, [level] steps deep, with its bullet or number in [target]; H heading, with its anchor in
 * [target]; I picture, with its address in [target] and its caption as text; N a side note; C program text;
 * R a row of a small table, with tabs between the cells; T a row of a wide table, written out.
 */
class Block(val kind: Char, val level: Int, val text: String, val spans: List<Span> = emptyList(), val target: String = "")

private val HIDDEN = setOf("reference", "mw-editsection", "navbox", "navbox-styles", "metadata", "ambox", "noprint", "mw-empty-elt", "reflist", "references",
    "mw-references-wrap", "sistersitebox", "side-box", "shortdescription", "sidebar", "vertical-navbox", "navbar", "infobox-navbar", "toc", "mw-cite-backlink",
    "Z3988", "bandeau-portail", "geo-nondefault", "geo-multi-punct", "mw-kartographer-map", "mw-kartographer-container", "mw-collapsible-toggle", "infobox-hiddenrow",
    "NavFrame", "navbox-inner", "catlinks", "mw-jump-link", "refbegin-columns", "mw-valign-text-top-hidden", "printonly", "nourlexpansion", "ext-phonos", "stub",
    "hidden-begin", "mw-ext-cite-error", "preview-warning", "mw-indicators", "legend-color", "portal", "portalbox", "taxobar", "wikidata-link", "bandeau-container", "bandeau-article")
private val HIDDEN_TAGS = setOf("head", "title", "svg", "form", "button", "select", "map", "object", "iframe", "template", "canvas", "source", "track")
private val BLOCK_TAGS = setOf("p", "div", "section", "center", "article", "address", "details", "summary", "aside", "main", "header", "footer")
private const val WIDEST_TABLE = 10
private const val GRID_LETTERS = 34

/** What the app shows of [html]. The facts box goes last: on this screen it would push away the text itself. */
fun parseArticle(html: String): List<Block> = blocks(listOf(parseHtml(html)))

/** A whole article, cut before the headings with an anchor in [top]. The first piece is the lead. */
fun parsePieces(html: String, top: Set<String>): List<List<Block>> {
    val root = parseHtml(html)
    val pages = root.children.filter { "mw-parser-output" in it.classes }.ifEmpty { listOf(root) }
    val pieces = arrayListOf(ArrayList<Node>())
    for (node in pages.flatMap { it.children }) {
        val heading = if (node.tag.length == 2 && node.tag[0] == 'h') node else if ("mw-heading" in node.classes) node.children.firstOrNull { it.tag.length == 2 && it.tag[0] == 'h' } else null
        if (heading?.attr("id")?.let { it in top } == true) pieces += ArrayList<Node>()
        pieces.last() += node
    }
    return pieces.map(::blocks)
}

private fun blocks(nodes: List<Node>): List<Block> {
    val facts = ArrayList<Block>()
    val flow = Flow(facts)
    nodes.forEach(flow::walk)
    flow.flush()
    return if (facts.isEmpty()) flow.blocks else flow.blocks + Block('H', 3, "Facts") + facts
}

fun plainText(html: String): String = parseArticle(html).joinToString(" ") { it.text }

private fun Node.isHidden() = tag in HIDDEN_TAGS || classes.any { it in HIDDEN } || attr("style")?.replace(" ", "")?.contains("display:none") == true

private class Rich(val text: String, val spans: List<Span>)

private class Flow(private val facts: MutableList<Block>?) {
    val blocks = ArrayList<Block>()
    private val text = StringBuilder()
    private val spans = ArrayList<Span>()
    private var kind = 'P'
    private var level = 0
    private var bullet = ""
    private var depth = 0
    private val later = ArrayList<Block>() // pictures wait for the end of their paragraph

    fun flush() {
        while (text.isNotEmpty() && text.last().let { it <= ' ' || it == '\u00a0' }) text.setLength(text.length - 1)
        if (text.isNotEmpty()) {
            val s = text.toString()
            blocks += Block(kind, level, s, spans.filter { it.start < s.length && it.end > it.start }.map { if (it.end > s.length) Span(it.start, s.length, it.kind, it.target) else it },
                if (kind == 'L') bullet else "")
            if (kind == 'L') { // what follows in the same item has no second bullet
                kind = 'P'
            }
        }
        text.setLength(0)
        spans.clear()
        blocks += later
        later.clear()
    }

    private fun write(s: String) {
        for (c in s) {
            if (c == '\u2060' || c == '\u00ad' || c == '\ufeff') continue // no sign at all, but some fonts draw one
            if (c == ' ' || c == '\n' || c == '\t' || c == '\r') {
                if (text.isNotEmpty() && text.last() != ' ' && text.last() != '\n') text.append(' ')
            } else text.append(c)
        }
    }

    private fun spanned(node: Node, kind: Char, target: String = "") {
        val from = text.length
        inside(node)
        if (text.length > from && text.substring(from).isNotBlank()) spans += Span(from, text.length, kind, target)
    }

    private fun inside(node: Node) = node.children.forEach(::walk)

    /** [node] as blocks of its own, in another style than what is around it. */
    private fun apart(newKind: Char, newLevel: Int, action: () -> Unit) {
        flush()
        val oldKind = kind
        val oldLevel = level
        kind = newKind
        level = newLevel
        action()
        flush()
        kind = oldKind
        level = oldLevel
    }

    fun walk(node: Node) {
        if (node.tag.isEmpty() && node.children.isEmpty()) return write(node.text)
        if (node.isHidden()) return
        if (facts != null && node.classes.any { it.startsWith("infobox") || it == "taxobox" } && (node.tag == "table" || node.tag == "div")) {
            val box = Flow(null)
            box.walk(node)
            box.flush()
            facts += box.blocks
            return
        }
        if ("mwe-math-element" in node.classes) return write(mathText(if (node.tag == "math") node else node.find { it.tag == "math" }))
        when (node.tag) {
            "br" -> if (text.isNotEmpty()) text.append('\n')
            "b", "strong", "dfn" -> spanned(node, 'b')
            "i", "em", "cite", "var" -> spanned(node, 'i')
            "code", "kbd", "tt", "samp" -> spanned(node, 'm')
            "sup" -> spanned(node, '^')
            "sub" -> spanned(node, '_')
            "a" -> if ("mw-file-description" in node.classes) picture(node, "") else link(node)
            "img" -> picture(node, "")
            "figure" -> {
                val caption = node.children.firstOrNull { it.tag == "figcaption" }?.let(::rich)
                if (node.find { it.tag == "video" || it.tag == "audio" } != null) sound(caption?.text ?: "") else picture(node, caption?.text ?: "")
            }
            "video", "audio" -> sound("")
            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                flush()
                val title = rich(node).text
                if (title.isNotEmpty()) blocks += Block('H', node.tag[1] - '0', title, target = node.attr("id") ?: "")
            }
            "ul", "ol" -> if ("gallery" in node.classes) gallery(node) else list(node)
            "dl" -> { flush(); node.children.forEach { item ->
                when (item.tag) {
                    "dt" -> apart('P', depth) { spanned(item, 'b') }
                    "dd" -> { depth++; apart('P', depth) { inside(item) }; depth-- }
                    "" -> Unit
                    else -> walk(item)
                }
            } }
            "blockquote" -> { depth++; apart('P', depth) { inside(node) }; depth-- }
            "pre" -> {
                flush()
                val code = StringBuilder()
                fun collect(n: Node) { if (n.tag == "br") code.append('\n') else if (n.tag.isEmpty()) code.append(n.text); n.children.forEach(::collect) }
                collect(node)
                if (code.isNotBlank()) blocks += Block('C', depth, code.toString().trim('\n').trimEnd().replace("\t", "    "))
            }
            "table" -> table(node)
            "hr" -> flush()
            in BLOCK_TAGS -> if (node.classes.any { it == "hatnote" || it == "dablink" || it == "homonymie" || it == "thumbcaption" }) apart('N', 0) { inside(node) }
                else { flush(); inside(node); flush() }
            else -> inside(node)
        }
    }

    private fun link(node: Node) {
        val target = node.attr("href")?.takeUnless { "new" in node.classes || "mw-selflink" in node.classes }?.let(::target)
        if (target == null) inside(node) else spanned(node, 'L', target)
    }

    private fun sound(caption: String) { later += Block('N', 0, if (caption.isEmpty()) "[Sound or video]" else "[Sound or video] $caption") }

    /** Flags and other small pictures in the text are left out, but a sign such as ♄ is written. */
    private fun picture(node: Node, caption: String) {
        val img = if (node.tag == "img") node else node.find { it.tag == "img" } ?: return
        if ((img.attr("width")?.toIntOrNull() ?: 0) < 70) return write(img.attr("alt")?.takeIf { it.length <= 2 } ?: "")
        val url = pictureUrl(img.attr("src") ?: return, img.attr("data-file-width")?.toIntOrNull() ?: 0) ?: return
        later += Block('I', 0, caption.ifEmpty { img.attr("alt") ?: "" }.replace('\n', ' '), target = url)
    }

    private fun gallery(node: Node) {
        flush()
        for (item in node.children) {
            if (item.tag != "li") continue
            val caption = item.find { "gallerytext" in it.classes }?.let(::rich)?.text
            if ("gallerycaption" in item.classes) blocks += Block('P', 0, rich(item).text) else picture(item, caption ?: "")
        }
        flush()
    }

    private fun list(node: Node) {
        flush()
        var number = node.attr("start")?.toIntOrNull() ?: 1
        val plain = "plainlist" in node.classes
        depth++
        for (item in node.children) {
            if (item.tag == "li") {
                val sign = if (node.tag == "ol") "${number++}." else if (plain) "" else "•"
                apart('L', depth) {
                    bullet = sign
                    for (child in item.children) {
                        val before = bullet
                        walk(child)
                        bullet = before
                    }
                }
            } else walk(item)
        }
        depth--
    }

    /** The text of [node] on its own, with everything in one line. */
    private fun rich(node: Node): Rich {
        val flow = Flow(null)
        node.children.forEach(flow::walk)
        flow.flush()
        val s = StringBuilder()
        val all = ArrayList<Span>()
        for (block in flow.blocks) {
            if (block.kind == 'I') {
                later += block
                continue
            }
            if (s.isNotEmpty()) s.append(if (block.kind == 'L') ", " else " ")
            block.spans.mapTo(all) { Span(it.start + s.length, it.end + s.length, it.kind, it.target) }
            s.append(block.text.replace('\n', ' ').replace('\t', ' '))
        }
        return Rich(s.toString(), all)
    }

    // === SECTION: Tables ===

    private class Cell(val rich: Rich, val header: Boolean, val copy: Boolean)

    private fun table(node: Node) {
        flush()
        val rowNodes = ArrayList<Node>()
        for (c in node.children) when (c.tag) {
            "tr" -> rowNodes += c
            "tbody", "thead", "tfoot" -> c.children.filterTo(rowNodes) { it.tag == "tr" }
            "caption" -> apart('P', 0) { spanned(c, 'b') }
        }
        rowNodes.removeAll { it.isHidden() }
        fun cells(row: Node) = row.children.filter { (it.tag == "td" || it.tag == "th") && !it.isHidden() }
        if (facts == null && blocksAreFacts(node)) return facts(rowNodes.map(::cells))
        val layout = node.attr("role") == "presentation" || rowNodes.all { cells(it).size <= 1 } || node.find { it.tag == "table" && !it.isHidden() } != null
        if (layout) {
            rowNodes.forEach { row -> cells(row).forEach { flush(); inside(it); flush() } }
            return
        }

        val grid = ArrayList<List<Cell?>>()
        val carried = HashMap<Int, Pair<Cell, Int>>() // column: a cell that goes on, and for how many rows
        for (row in rowNodes) {
            val line = ArrayList<Cell?>()
            fun carry() {
                while (true) {
                    val (cell, more) = carried[line.size] ?: return
                    if (more <= 1) carried.remove(line.size) else carried[line.size] = cell to more - 1
                    line += cell
                }
            }
            for (c in cells(row)) {
                carry()
                val cell = Cell(rich(c), c.tag == "th", false)
                val down = c.attr("rowspan")?.trim()?.toIntOrNull()?.coerceIn(1, 500) ?: 1
                val across = c.attr("colspan")?.trim()?.toIntOrNull()?.coerceIn(1, 50) ?: 1
                for (i in 0 until across) {
                    if (down > 1) carried[line.size] = Cell(cell.rich, cell.header, true) to down - 1
                    line += if (i == 0 || cell.header) cell else null // a wide cell counts once, a wide title for all its columns
                }
            }
            carry()
            if (line.any { it != null && it.rich.text.isNotEmpty() }) grid += line
        }
        val columns = grid.maxOfOrNull { it.size } ?: return flush()
        val titleRows = grid.takeWhile { row -> row.all { it == null || it.header } }.size.let { if (it == grid.size) 0 else it }
        val pictures = ArrayList(later)
        later.clear()
        if (columns > WIDEST_TABLE) blocks += Block('N', 0, "[Table with $columns columns and ${grid.size - titleRows} rows: too wide for this screen]")
        else if (grid.all { row -> row.size == columns && row.none { it == null } } && titleRows <= 1 &&
            (0 until columns).sumOf { x -> grid.maxOf { it[x]!!.rich.text.length } + 2 } <= GRID_LETTERS) grid.forEachIndexed { y, row -> small(row, y < titleRows) }
        else {
            val all = (0 until columns).map { x -> grid.take(titleRows).mapNotNull { it.getOrNull(x)?.rich?.text?.ifEmpty { null } }.distinct() }
            val titles = all.map { own -> if (own.size > 1 && all.count { it.lastOrNull() == own.last() } > 1) own.joinToString(", ") else own.lastOrNull() ?: "" }
            grid.drop(titleRows).forEach { written(it, titles) }
        }
        later += pictures
        flush()
    }

    private fun blocksAreFacts(node: Node) = node.classes.any { it.startsWith("infobox") || it == "taxobox" }

    private fun add(rich: Rich) {
        rich.spans.mapTo(spans) { Span(it.start + text.length, it.end + text.length, it.kind, it.target) }
        text.append(rich.text)
    }

    private fun bold(rich: Rich) {
        val from = text.length
        add(rich)
        spans += Span(from, text.length, 'b')
    }

    private fun small(row: List<Cell?>, titles: Boolean) = apart('R', if (titles) 1 else 0) {
        row.forEachIndexed { x, cell ->
            if (x > 0) text.append('\t')
            if (cell!!.header) bold(cell.rich) else add(cell.rich)
        }
    }

    private fun written(row: List<Cell?>, titles: List<String>) = apart('T', 0) {
        row.forEachIndexed { x, cell ->
            if (cell == null || cell.rich.text.isEmpty()) return@forEachIndexed
            val title = titles.getOrNull(x)?.trimEnd(':') ?: ""
            if (text.isEmpty()) {
                if (cell.rich.text.length <= 3 && title.isNotEmpty() && row.size > 2) text.append(title).append(' ')
                bold(cell.rich)
                if (titles.all { it.isEmpty() } && row.size == 2) text.append(if (cell.rich.text.endsWith(":")) " " else ": ")
            } else {
                if (!text.endsWith(": ")) text.append('\n')
                if (title.isNotEmpty()) text.append(title).append(": ")
                add(cell.rich)
            }
        }
    }

    private fun facts(rows: List<List<Node>>) = rows.forEach { row ->
        if (row.any { cell -> cell.find { it.tag == "table" && !it.isHidden() } != null }) return@forEach row.forEach { flush(); inside(it); flush() }
        val parts = row.map { it to rich(it) }.filter { it.second.text.isNotEmpty() }
        apart('P', 0) {
            parts.forEachIndexed { i, (cell, rich) ->
                if (i == 1) text.append(if (parts[0].second.text.endsWith(":")) " " else ": ") else if (i > 1) text.append(" · ")
                if (cell.tag == "th" || i == 0 && parts.size > 1) bold(rich) else add(rich)
            }
        }
    }
}

// === SECTION: Links and pictures ===

/** "w:Title" in the same Wikipedia, "x:fr:Titre" in another one, "#place" on the same page, "e:https://..." anywhere else, or null. */
fun target(href: String): String? = when {
    href.startsWith("#") -> if (href.startsWith("#cite")) null else "#" + decode(href.drop(1))
    href.startsWith("/wiki/") -> "w:" + decode(href.drop(6)).replace('_', ' ')
    href.startsWith("/w/") -> null
    else -> {
        val url = if (href.startsWith("//")) "https:$href" else href
        val own = Regex("https://([a-z-]+)\\.wikipedia\\.org/wiki/([^?]+)").matchEntire(url)
        if (own != null && own.groupValues[1] != "www") "x:${own.groupValues[1]}:" + decode(own.groupValues[2]).replace('_', ' ')
        else if (url.startsWith("https://") || url.startsWith("http://")) "e:$url" else null
    }
}

private fun decode(s: String) = try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { s }

private val WIDTHS = listOf(500, 330, 250) // of those that Wikimedia allows: https://www.mediawiki.org/wiki/Common_thumbnail_sizes

/** A size that fits the memory and can still be zoomed into. Only from Wikimedia's own picture server. */
fun pictureUrl(src: String, fileWidth: Int): String? {
    val url = (if (src.startsWith("//")) "https:$src" else src).substringBefore('?')
    if (!Regex("https://[a-z]+\\.wikimedia\\.org/.+").matches(url)) return null
    if ("/thumb/" !in url) return url
    val vector = ".svg/" in url
    val width = WIDTHS.firstOrNull { vector || it < fileWidth } ?: return url
    return url.replace(Regex("/((?:[a-z]+\\d*-)*)\\d+px-"), "/$1${width}px-")
}

// === SECTION: Formulas ===

private const val FORMULA = "[formula]"
private const val RAISE = "0123456789+-−=()ni"
private const val RAISED = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁻⁼⁽⁾ⁿⁱ"
private const val LOWER = "0123456789+-−=()aeijnox"
private const val LOWERED = "₀₁₂₃₄₅₆₇₈₉₊₋₋₌₍₎ₐₑᵢⱼₙₒₓ"

/** A simple formula in letters, such as x = (−b ± √(b² − 4ac))/2a, and [FORMULA] for any other. */
fun mathText(math: Node?): String =
    math?.let(::formula)?.replace(Regex("\\s+"), " ")?.trim()?.replace(Regex("(^|[(=] ?)− "), "$1−")?.takeIf { it.isNotEmpty() && it.length <= 120 } ?: FORMULA

private fun formula(node: Node): String? {
    if (node.tag.isEmpty() && node.children.isEmpty()) return Normalizer.normalize(node.text, Normalizer.Form.NFKC).filter { it !in '\u2060'..'\u2064' && it != '\u200b' } // plain letters for bold ones
    val parts = node.children.filter { it.tag.isNotEmpty() }
    fun part(i: Int) = parts.getOrNull(i)?.let(::formula)?.trim()
    return when (node.tag) {
        "annotation", "annotation-xml", "mspace", "mphantom" -> " "
        "mtable", "menclose", "mmultiscripts", "munderover", "munder", "merror" -> null
        "mover" -> if (part(1)?.let { it.length == 1 && it[0] in "¯‾→^˙~" } == true) null else part(0)
        "mo" -> node.children.joinToString("") { formula(it) ?: "" }.trim().let { if (it.length == 1 && it[0] in "=<>≤≥≠≈≡→⇒+−±∓×·∈∝∼") " $it " else if (it == "-") " − " else it }
        "msup" -> (part(0) ?: return null) + (small(part(1) ?: return null, RAISE, RAISED, '^'))
        "msub" -> (part(0) ?: return null) + (small(part(1) ?: return null, LOWER, LOWERED, '_'))
        "msubsup" -> (part(0) ?: return null) + small(part(1) ?: return null, LOWER, LOWERED, '_') + small(part(2) ?: return null, RAISE, RAISED, '^')
        "mfrac" -> "${grouped(part(0) ?: return null)}/${grouped(part(1) ?: return null)}"
        "msqrt" -> "√" + grouped(together(node)?.trim() ?: return null)
        "mroot" -> null
        else -> together(node)
    }
}

private fun together(node: Node): String? {
    val out = StringBuilder()
    for (child in node.children) out.append(formula(child) ?: return null)
    return out.toString()
}

private fun grouped(x: String) = if (x.length <= 1 || x.all { it.isDigit() } || x.length <= 2 && x.all { it.isLetterOrDigit() }) x else "($x)"

private fun small(x: String, from: String, to: String, sign: Char): String {
    val tight = x.replace(" ", "")
    return if (tight.all { it in from }) tight.map { to[from.indexOf(it)] }.joinToString("") else if (tight == "′" || tight == "∘") tight.replace('∘', '°') else sign + grouped(tight)
}
