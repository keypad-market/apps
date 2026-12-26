package io.github.djmcc34.dogear

import java.io.InputStream
import java.io.OutputStream
import org.xml.sax.Attributes

private val DOCUMENT = Regex("word/document\\d*\\.xml")
private val RELATIONS = Regex("word/_rels/document\\d*\\.xml\\.rels")

/** Elements with old versions of the text, or a second version for old programs. */
private val SKIPPED = setOf(
    "Fallback", "moveFrom", "sectPr", "pPrChange", "rPrChange", "tblPrChange", "trPrChange", "tcPrChange", "tblPrExChange", "tblGridChange",
)
private const val LONGEST_BLOCK = 4000
private const val MOST_TEXT = 64L shl 20

/** Turns a .docx file into lines for [wordBlock]. */
class Word(private val parts: Parts) {
    private class Style(var parent: String? = null, var bold: Boolean? = null, var italic: Boolean? = null) {
        var name = ""
        var outline: Int? = null
        var list: String? = null
        var level: Int? = null
    }

    private class Level(var start: Int = 1, var format: String = "decimal", var text: String = "")
    private class Numbering(val abstract: String) {
        val starts = HashMap<Int, Int>()
    }

    private val styles = HashMap<String, Style>()
    private val levels = HashMap<String, Array<Level>>()
    private val numberings = HashMap<String, Numbering>()
    private val targets = HashMap<String, String>()

    fun convert(to: OutputStream) {
        // The document needs these, and they may come after it.
        parts.each { name, content ->
            when {
                name == "word/styles.xml" -> content.xml(StyleReader())
                name == "word/numbering.xml" -> content.xml(NumberingReader())
                RELATIONS.matches(name) -> content.xml(object : Handler() {
                    override fun start(name: String, a: Attributes) {
                        if (name == "Relationship" && a["TargetMode"] != "External") targets[a["Id"] ?: return] = a["Target"] ?: return
                    }
                })
            }
            false
        }
        var found = false
        val out = to.bufferedWriter()
        parts.each { name, content ->
            if (DOCUMENT.matches(name)) {
                found = true
                var written = 0L
                content.xml(DocumentReader { line ->
                    written += line.length
                    if (written > MOST_TEXT) throw TooLarge()
                    out.write(line)
                    out.write("\n")
                })
            }
            found
        }
        if (!found) throw Damaged()
        out.flush()
    }

    private fun Attributes.on() = this["val"].let { it != "0" && it != "false" && it != "off" && it != "none" }

    private inner class StyleReader : Handler() {
        private var style: Style? = null

        override fun start(name: String, a: Attributes) {
            if (name == "style") style = Style().also { styles[a["styleId"] ?: return] = it }
            val s = style ?: return
            when (name) {
                "name" -> s.name = a["val"].orEmpty().lowercase()
                "basedOn" -> s.parent = a["val"]
                "b" -> s.bold = a.on()
                "i" -> s.italic = a.on()
                "outlineLvl" -> s.outline = a["val"]?.toIntOrNull()
                "numId" -> s.list = a["val"]
                "ilvl" -> s.level = a["val"]?.toIntOrNull()
            }
        }

        override fun end(name: String) {
            if (name == "style") style = null
        }
    }

    private inner class NumberingReader : Handler() {
        private var all: Array<Level>? = null
        private var level: Level? = null
        private var numbering: Numbering? = null
        private var override = 0

        override fun start(name: String, a: Attributes) {
            when (name) {
                "abstractNum" -> all = Array(9) { Level() }.also { levels[a["abstractNumId"].orEmpty()] = it }
                "lvl" -> level = a["ilvl"]?.toIntOrNull()?.let { all?.getOrNull(it) }
                "start" -> level?.start = a["val"]?.toIntOrNull() ?: 1
                "numFmt" -> level?.format = a["val"].orEmpty()
                "lvlText" -> level?.text = a["val"].orEmpty()
                "num" -> {
                    all = null
                    current = a["numId"].orEmpty()
                }
                "abstractNumId" -> numbering = Numbering(a["val"].orEmpty()).also { numberings[current] = it }
                "lvlOverride" -> override = a["ilvl"]?.toIntOrNull() ?: 0
                "startOverride" -> numbering?.starts?.put(override, a["val"]?.toIntOrNull() ?: 1)
            }
        }

        private var current = ""

        override fun end(name: String) {
            if (name == "lvl") level = null
        }
    }

    /** Looks something up in a style and those it is based on. */
    private fun <T : Any> style(id: String?, what: (Style) -> T?): T? {
        var next = id
        repeat(20) {
            val s = styles[next ?: return null] ?: return null
            what(s)?.let { return it }
            next = s.parent
        }
        return null
    }

    private class Table {
        val grid = mutableListOf<Int>()
        val cells = mutableListOf<StringBuilder>()
        val widths = mutableListOf<Int>()
        var column = 0
        var span = 1
    }

    private inner class DocumentReader(private val write: (String) -> Unit) : Handler() {
        private var skipping = 0
        private var drawing = 0

        // The drawing that is being read
        private var picture: String? = null
        private var title = ""
        private var missing = Missing.DRAWING

        // The paragraph
        private val text = StringBuilder()
        private var styleId: String? = null
        private var outline: Int? = null
        private var list: String? = null
        private var level: Int? = null
        private var written = false

        // The run, and how the text before it was
        private var inRun = false
        private var inText = false
        private var runStyle: String? = null
        private var bold: Boolean? = null
        private var italic: Boolean? = null
        private var hidden = false
        private var boldNow = false
        private var italicNow = false

        private val tables = ArrayDeque<Table>()
        private val pictures = mutableListOf<String>()
        private var pictureCount = 0
        private var blank = true
        private val counters = HashMap<String, IntArray>()
        private val started = HashSet<String>()

        override fun start(name: String, a: Attributes) {
            if (skipping > 0 || name in SKIPPED) {
                skipping++
                return
            }
            if (drawing > 0 || name == "drawing" || name == "pict" || name == "object") {
                if (drawing++ == 0) {
                    picture = null
                    title = ""
                    missing = if (name == "object") Missing.OBJECT else Missing.DRAWING
                }
                return look(name, a)
            }
            when (name) {
                "p" -> {
                    text.clear()
                    styleId = null
                    outline = null
                    list = null
                    level = null
                    written = false
                }
                "pStyle" -> styleId = a["val"]
                "outlineLvl" -> outline = a["val"]?.toIntOrNull()
                "numId" -> list = a["val"]
                "ilvl" -> level = a["val"]?.toIntOrNull()
                "r" -> {
                    inRun = true
                    runStyle = null
                    bold = null
                    italic = null
                    hidden = false
                }
                "rStyle" -> if (inRun) runStyle = a["val"]
                "b" -> if (inRun) bold = a.on()
                "i" -> if (inRun) italic = a.on()
                "vanish" -> if (inRun) hidden = a.on()
                "t" -> inText = inRun
                "tab" -> if (inRun) add(TAB)
                "br", "cr" -> if (inRun && a["type"].let { it == null || it == "textWrapping" }) add(BREAK)
                "noBreakHyphen" -> if (inRun) add('-')
                "sym" -> if (inRun) add(a["char"]?.toIntOrNull(16)?.toChar()?.takeIf { it < '\uE000' } ?: '•')
                "tbl" -> {
                    if (tables.size > 50) throw Damaged()
                    tables.addLast(Table())
                }
                "gridCol" -> tables.lastOrNull()?.grid?.add(a["w"]?.toIntOrNull() ?: 1)
                "tr" -> tables.lastOrNull()?.run {
                    cells.clear()
                    widths.clear()
                    column = 0
                }
                "tc" -> tables.lastOrNull()?.run {
                    cells += StringBuilder()
                    span = 1
                }
                "gridSpan" -> tables.lastOrNull()?.span = a["val"]?.toIntOrNull()?.coerceIn(1, 100) ?: 1
            }
        }

        /** Inside a drawing only the picture counts, or what else it is. */
        private fun look(name: String, a: Attributes) {
            when (name) {
                "blip" -> if (picture == null) picture = targets[a["embed"]]
                "imagedata" -> if (picture == null) picture = targets[a["id"]]
                "docPr" -> title = (a["descr"]?.ifBlank { null } ?: a["title"]).orEmpty()
                "chart" -> missing = Missing.CHART
                "relIds" -> missing = Missing.DIAGRAM
                "txbxContent" -> missing = Missing.TEXT_BOX
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (!inText || skipping > 0 || drawing > 0) return
            add(ch, start, length)
        }

        private fun add(c: Char) = add(charArrayOf(c), 0, 1)

        private fun add(chars: CharArray, start: Int, length: Int) {
            if (hidden) return
            val isBold = bold ?: style(runStyle) { it.bold } ?: style(styleId) { it.bold } ?: false
            val isItalic = italic ?: style(runStyle) { it.italic } ?: style(styleId) { it.italic } ?: false
            for (i in start until start + length) {
                if (isBold != boldNow) text.append(BOLD)
                if (isItalic != italicNow) text.append(ITALIC)
                boldNow = isBold
                italicNow = isItalic
                val c = chars[i]
                text.append(if (c == '\n' || c == '\r' || c == '\t') ' ' else c)
                if (text.length >= LONGEST_BLOCK && c == ' ' && tables.isEmpty()) paragraph()
            }
        }

        override fun end(name: String) {
            if (skipping > 0) {
                skipping--
                return
            }
            if (drawing > 0) {
                if (--drawing == 0) drawn()
                return
            }
            when (name) {
                "t" -> inText = false
                "r" -> inRun = false
                "p" -> paragraph()
                "tc" -> tables.lastOrNull()?.run {
                    widths += (column until column + span).sumOf { grid.getOrElse(it) { 1 }.coerceIn(1, 100_000) }
                    column += span
                }
                "tr" -> if (tables.size == 1) row(tables.last())
                "tbl" -> tables.removeLastOrNull()
            }
        }

        private fun drawn() {
            val target = picture
            val line = if (target == null) "X\t$missing" else {
                val path = if (target.startsWith("/")) target.drop(1) else "word/$target"
                "I\t${title.clean().ifEmpty { path.substringAfterLast('/') }}\t${path.clean()}"
            }
            if (target != null) pictureCount++
            pictures += line
        }

        private fun String.clean() = map { if (it < ' ') ' ' else it }.joinToString("").trim().take(200)

        private fun paragraph() {
            if (boldNow) text.append(BOLD)
            if (italicNow) text.append(ITALIC)
            boldNow = false
            italicNow = false
            val marker = if (written) "" else marker()
            val cell = tables.lastOrNull()?.let { tables.firstNotNullOfOrNull { t -> t.cells.lastOrNull() } }
            if (cell != null) {
                if (cell.length < LONGEST_BLOCK * 5 && (text.isNotBlank() || marker.isNotEmpty())) {
                    if (cell.isNotEmpty()) cell.append(BREAK)
                    if (marker.isNotEmpty()) cell.append(marker).append(' ')
                    cell.append(text)
                }
            } else {
                val empty = text.isBlank()
                // One empty line is a gap. More of them only cost scrolling.
                if (!empty || marker.isNotEmpty() || (!blank && pictures.isEmpty() && !written)) {
                    val depth = if (list != null || marker.isNotEmpty()) indent else 0
                    write("P\t${heading()}\t$depth\t$marker\t$text")
                    blank = empty && marker.isEmpty()
                }
                pictures()
            }
            text.clear()
            written = true
        }

        private fun pictures() {
            if (pictures.isNotEmpty()) blank = false
            pictures.forEach(write)
            pictures.clear()
        }

        private fun row(table: Table) {
            if (table.cells.any { it.isNotBlank() }) write("T\t${table.widths.joinToString(",")}\t${table.cells.joinToString("\t")}")
            blank = false
            pictures()
        }

        private fun heading(): Int {
            val byName = style(styleId) { s ->
                if (s.name == "title") 1 else s.name.removePrefix("heading ").takeIf { it != s.name }?.toIntOrNull()
            }
            val level = byName ?: ((outline ?: style(styleId) { it.outline } ?: 9) + 1)
            return if (level in 1..9) level.coerceAtMost(6) else 0
        }

        private var indent = 0

        private fun marker(): String {
            val id = list ?: style(styleId) { it.list } ?: return ""
            val numbering = numberings[id] ?: return "" // 0 takes a paragraph out of its list
            val level = (level ?: style(styleId) { it.level } ?: 0).coerceIn(0, 8)
            val all = levels[numbering.abstract] ?: return ""
            indent = level
            val counter = counters.getOrPut(numbering.abstract) { IntArray(9) { all[it].start - 1 } }
            if (started.add(id)) for ((l, start) in numbering.starts) if (l in 0..8) counter[l] = start - 1
            counter[level]++
            for (l in level + 1..8) counter[l] = all[l].start - 1
            if (all[level].format == "none") return ""
            if (all[level].format == "bullet") return "•"
            return Regex("%([1-9])").replace(all[level].text) {
                val l = it.groupValues[1].toInt() - 1
                // A deeper item can come before any of the level above.
                numeral(counter[l].coerceAtLeast(all[l].start), all[l].format)
            }.clean()
        }
    }
}

fun numeral(n: Int, format: String): String = when (format) {
    "lowerLetter", "upperLetter" -> {
        val letter = 'a' + (n - 1).coerceAtLeast(0) % 26
        letter.toString().repeat(((n - 1).coerceAtLeast(0) / 26 + 1).coerceAtMost(9))
    }
    "lowerRoman", "upperRoman" -> buildString {
        var rest = n.coerceIn(0, 3999)
        for ((value, sign) in listOf(
            1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i",
        )) while (rest >= value) {
            append(sign)
            rest -= value
        }
    }
    else -> n.toString()
}.let { if (format.startsWith("upper")) it.uppercase() else it }

/** Copies one part out of the file, for a picture. */
fun extract(parts: Parts, path: String, to: OutputStream) {
    var found = false
    val wanted = path.split('/').fold(emptyList<String>()) { all, s -> if (s == "..") all.dropLast(1) else all + s }.joinToString("/")
    parts.each { name, content: InputStream ->
        if (name == wanted) {
            content.copyTo(to)
            found = true
        }
        found
    }
    if (!found) throw Damaged()
}
