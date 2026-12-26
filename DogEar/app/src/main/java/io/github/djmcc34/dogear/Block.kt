package io.github.djmcc34.dogear

// A Word file is turned into a text file with one block on each line, so that it is read in chunks like any other text.
// These characters can't occur in XML, and so not in the text of the document.
const val BOLD = '\u0001'
const val ITALIC = '\u0002'
const val BREAK = '\u0003'
const val TAB = '\u0004'

/** What can't be shown, said in its place. */
enum class Missing { CHART, DIAGRAM, TEXT_BOX, DRAWING, OBJECT }

/** One paragraph, table row or picture, ready to be laid out. */
class Block(
    val text: String, val bold: List<IntRange> = emptyList(), val italic: List<IntRange> = emptyList(),
    /** 1 to 6, or 0 for normal text. */
    val heading: Int = 0,
    val indent: Int = 0, val marker: String = "",
    /** A table row, with the share of the width that each cell gets. */
    val cells: List<Block> = emptyList(), val widths: List<Int> = emptyList(),
    /** Where a picture is in the file. */
    val picture: String? = null, val missing: Missing? = null,
) {
    /** The texts to search in. */
    val parts get() = cells.ifEmpty { listOf(this) }
}

/** Reads a line that [Word] wrote. */
fun wordBlock(line: String): Block {
    val f = line.split('\t')
    return when {
        f[0] == "P" && f.size == 5 -> styled(f[4], f[1].toIntOrNull()?.coerceIn(0, 6) ?: 0, f[2].toIntOrNull()?.coerceIn(0, 8) ?: 0, f[3])
        f[0] == "T" && f.size > 2 -> {
            val widths = f[1].split(',').map { it.toIntOrNull()?.coerceAtLeast(1) ?: 1 }
            Block("", cells = f.drop(2).map { styled(it) }, widths = List(f.size - 2) { widths.getOrElse(it) { 1 } })
        }
        f[0] == "I" && f.size == 3 -> Block(f[1], picture = f[2])
        f[0] == "X" && f.size == 2 -> Block("", missing = Missing.entries.find { it.name == f[1] } ?: Missing.DRAWING)
        else -> Block(line)
    }
}

private fun styled(raw: String, heading: Int = 0, indent: Int = 0, marker: String = ""): Block {
    val text = StringBuilder()
    val bold = mutableListOf<IntRange>()
    val italic = mutableListOf<IntRange>()
    var boldFrom = -1
    var italicFrom = -1
    for (c in raw + BOLD + ITALIC) when (c) {
        BOLD -> if (boldFrom < 0) boldFrom = text.length else {
            if (text.length > boldFrom) bold += boldFrom until text.length
            boldFrom = -1
        }
        ITALIC -> if (italicFrom < 0) italicFrom = text.length else {
            if (text.length > italicFrom) italic += italicFrom until text.length
            italicFrom = -1
        }
        BREAK -> text.append('\n')
        TAB -> text.append('\t')
        else -> text.append(c)
    }
    return Block(text.toString(), bold, italic, heading, indent, marker)
}

private val HEADING = Regex("(#{1,6})\\s+(.*?)\\s*#*")
private val ITEM = Regex("(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)")
private val STRONG = Regex("\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*")

/** A line of a .md file. Only headings, lists and bold: everything else is readable as it is. */
fun markdownBlock(line: String): Block {
    HEADING.matchEntire(line)?.let { return Block(it.groupValues[2].replace("**", ""), heading = it.groupValues[1].length) }
    val item = ITEM.matchEntire(line)
    val raw = item?.groupValues?.get(3) ?: line
    val marker = item?.groupValues?.get(2)?.let { if (it.length == 1) "•" else it }.orEmpty()
    val indent = item?.let { (it.groupValues[1].replace("\t", "    ").length / 2).coerceAtMost(8) } ?: 0
    return styled(raw.replace(STRONG, "$BOLD$1$BOLD"), 0, indent, marker)
}
