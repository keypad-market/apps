package io.github.djmcc34.dogear

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** The formats that Excel files name only by number. [SHORT_DATE] looks different in every country. */
private const val SHORT_DATE = "\u0001"
private val TENS = intArrayOf(1, 10, 100, 1000)
private val BUILT_IN = mapOf(
    1 to "0", 2 to "0.00", 3 to "#,##0", 4 to "#,##0.00", 5 to "$#,##0_);($#,##0)", 6 to "$#,##0_);($#,##0)", 7 to "$#,##0.00_);($#,##0.00)",
    8 to "$#,##0.00_);($#,##0.00)", 9 to "0%", 10 to "0.00%", 11 to "0.00E+00", 12 to "# ?/?", 13 to "# ??/??", 14 to SHORT_DATE,
    15 to "d-mmm-yy", 16 to "d-mmm", 17 to "mmm-yy", 18 to "h:mm AM/PM", 19 to "h:mm:ss AM/PM", 20 to "h:mm", 21 to "h:mm:ss",
    22 to "$SHORT_DATE h:mm", 37 to "#,##0_);(#,##0)", 38 to "#,##0_);(#,##0)", 39 to "#,##0.00_);(#,##0.00)", 40 to "#,##0.00_);(#,##0.00)",
    41 to "#,##0_);(#,##0);\"-\"", 42 to "$#,##0_);($#,##0);$\"-\"", 43 to "#,##0.00_);(#,##0.00);\"-\"", 44 to "$#,##0.00_);($#,##0.00);$\"-\"",
    45 to "mm:ss", 46 to "[h]:mm:ss", 47 to "mm:ss.0", 48 to "##0.0E+0", 49 to "@",
) + ((27..36) + (50..58)).associateWith { SHORT_DATE }

fun builtInFormat(id: Int) = BUILT_IN[id] ?: "General"

/**
 * A number as its digits and the place of the point: 0.012 has the digits 12 and the point at -1. Android's BigDecimal does
 * the same, but in native code with its own memory, which is slow for a million cells.
 */
class Decimal private constructor(val negative: Boolean, val digits: String, val point: Int) {
    val isZero get() = digits.isEmpty()

    fun abs() = Decimal(false, digits, point)
    fun toDouble() = toString().toDouble()
    fun moved(places: Int) = Decimal(negative, digits, if (isZero) 0 else point + places)

    /** With at most [places] digits behind the point; half is rounded up. */
    fun rounded(places: Int) = cut(point + places)

    fun cut(keep: Int): Decimal {
        if (keep >= digits.length) return this
        if (keep < 0) return of(negative, "", 0)
        if (digits[keep] < '5') return of(negative, digits.substring(0, keep), point)
        var i = keep - 1
        while (i >= 0 && digits[i] == '9') i--
        return if (i < 0) of(negative, "1", point + 1) else of(negative, digits.substring(0, i) + (digits[i] + 1), point)
    }

    /** The digits before the point, none when there is only a zero. */
    fun whole() = if (point <= 0) "" else digits.take(point).padEnd(point, '0')

    /** The digits behind the point. */
    fun fraction() = if (point >= digits.length) "" else if (point >= 0) digits.substring(point) else "0".repeat(-point) + digits

    override fun toString() = when {
        isZero -> "0"
        point !in -10..20 -> (if (negative) "-" else "") + digits[0] + (if (digits.length > 1) "." + digits.substring(1) else "") +
            "E" + (if (point > 0) "+" else "") + (point - 1)
        else -> (if (negative) "-" else "") + whole().ifEmpty { "0" } + fraction().let { if (it.isEmpty()) "" else ".$it" }
    }

    companion object {
        private fun of(negative: Boolean, digits: String, point: Int): Decimal {
            val start = digits.indexOfFirst { it != '0' }
            return if (start < 0) Decimal(false, "", 0) else Decimal(negative, digits.substring(start).trimEnd('0'), point - start)
        }

        /** Null when it isn't a number. Fifteen digits stay, as in Excel: files say 441.89749999999998 for 441.8975. */
        fun parse(text: String): Decimal? {
            val e = text.indexOfFirst { it == 'e' || it == 'E' }
            val power = if (e < 0) 0 else text.substring(e + 1).toIntOrNull()?.takeIf { it in -400..400 } ?: return null
            val number = (if (e < 0) text else text.substring(0, e)).removePrefix("+")
            val digits = number.removePrefix("-")
            val at = digits.indexOf('.')
            val all = if (at < 0) digits else digits.substring(0, at) + digits.substring(at + 1)
            if (all.isEmpty() || all.length > 400 || all.any { it !in '0'..'9' }) return null
            return of(number.startsWith('-'), all, (if (at < 0) all.length else at) + power).cut(15)
        }
    }
}

/** A number without a format, in at most eleven letters. */
fun general(v: Decimal): String {
    if (v.isZero) return "0"
    if (v.point > 11 || v.point < -3 && v.digits.length - v.point > 9) {
        val m = v.cut(6)
        val e = m.point - 1
        return m.moved(-e).toString() + "E" + (if (e < 0) "-" else "+") + kotlin.math.abs(e).toString().padStart(2, '0')
    }
    return v.rounded((10 - maxOf(v.point, 1)).coerceIn(0, 9)).toString()
}

/** A number format of Excel, such as `#,##0.00;[Red]-#,##0.00` or `d/m/yyyy`. [shortDate] is the format of the phone's country. */
class CellFormat(code: String, private val date1904: Boolean = false, shortDate: String = "m/d/yyyy") {
    /** D: a digit, T: a part of a date, A: AM/PM, G: General, L: text to show; the others are themselves. */
    private class Token(val type: Char, val text: String)

    private class Section(val tokens: List<Token>, val test: ((Double) -> Boolean)?) {
        val isDate = tokens.any { it.type == 'T' || it.type == 'A' }
        val isText = tokens.any { it.type == '@' }
    }

    private val sections = sections(code.replace(SHORT_DATE, shortDate))
    private val hasDates = sections.any { it.isDate }
    private val numeric = sections.filterIndexed { i, s -> i < 3 && !(s.isText && i > 0) }.ifEmpty { sections.take(1) }

    fun isDate(value: Decimal) = hasDates && section(value).first?.isDate == true

    fun text(value: String): String {
        val s = sections.getOrNull(3) ?: sections.last().takeIf { it.isText } ?: return value
        return s.tokens.joinToString("") { if (it.type == '@') value else if (it.type == 'L') it.text else "" }
    }

    fun number(exact: Decimal): String {
        val (s, signed) = section(exact)
        if (s == null || s.isText) return general(exact)
        if (s.isDate) return date(s.tokens, exact.toDouble()) ?: general(exact)
        if (s.tokens.size == 1 && s.tokens[0].type == 'G') return general(if (signed) exact else exact.abs())
        val shown = if (s.tokens.any { it.type == 'G' }) {
            s.tokens.joinToString("") { if (it.type == 'G') general(exact.abs()) else if (it.type == 'L') it.text else "" }
        } else digits(s.tokens, exact.abs())
        // Something that was rounded to nothing has no sign.
        val minus = signed && exact.negative && (s.tokens.none { it.type == 'D' || it.type == 'G' } || shown.any { it in '1'..'9' })
        return ((if (minus) "-" else "") + shown).trim()
    }

    /** Which part of the format counts for a value, and whether a minus is still missing then. */
    private fun section(of: Decimal): Pair<Section?, Boolean> {
        if (numeric.any { it.test != null }) {
            val value = of.toDouble()
            val i = numeric.indices.firstOrNull { numeric[it].test?.invoke(value) ?: (it > 0 || value > 0) }
            return i?.let { numeric[it] } to true
        }
        return when {
            of.negative && numeric.size > 1 -> numeric[1] to false
            of.isZero && numeric.size > 2 -> numeric[2] to false
            else -> numeric[0] to true
        }
    }

    // --- Numbers ---

    private fun digits(tokens: List<Token>, from: Decimal): String {
        val lastDigit = tokens.indexOfLast { it.type == 'D' }
        if (lastDigit < 0) return tokens.joinToString("") { if (it.type == 'L' || it.type == '%') it.text else "" }
        var value = from.moved(2 * tokens.count { it.type == '%' })
        val exponent = tokens.indexOfFirst { it.type == 'E' }
        val slash = tokens.indexOfFirst { it.type == '/' }
        if (slash > 0) return fraction(tokens, slash, value)
        val end = if (exponent > 0) exponent else tokens.size
        val point = tokens.indexOfFirst { it.type == '.' }.let { if (it in 0 until end) it else end }
        // Commas behind the last digit stand for thousands that are left out.
        val lastWhole = (0 until point).lastOrNull { tokens[it].type == 'D' } ?: -1
        val scaling = (0 until end).count { i -> tokens[i].type == ',' && (i > lastDigitBefore(tokens, end) || i in lastWhole + 1 until point) }
        val grouped = (0 until lastWhole).any { i -> tokens[i].type == ',' && (0 until i).any { tokens[it].type == 'D' } }
        value = value.moved(-3 * scaling)
        val whole = (0 until point).filter { tokens[it].type == 'D' }
        val parts = (point until end).filter { tokens[it].type == 'D' }
        var power = 0
        if (exponent > 0) {
            val step = maxOf(1, whole.size)
            if (!value.isZero) power = Math.floorDiv(value.point - 1, step) * step
            if (value.moved(-power).rounded(parts.size).point > step) power += step
            value = value.moved(-power)
        }
        value = value.rounded(parts.size)
        val before = value.whole()
        val after = value.fraction().padEnd(parts.size, '0')
        return buildString {
            for ((i, t) in tokens.withIndex()) when (t.type) {
                'L', '%' -> append(t.text)
                '.' -> append('.')
                'E' -> append('E').append(if (power < 0) "-" else if (t.text == "+") "+" else "")
                'D' -> if (i < point) {
                    // The first place takes all the digits that have no place of their own.
                    val at = whole.indexOf(i)
                    val fromRight = whole.size - 1 - at
                    for (p in (if (at == 0) maxOf(before.length - 1, fromRight) else fromRight) downTo fromRight) {
                        val digit = before.getOrNull(before.length - 1 - p) ?: when (t.text) { "0" -> '0'; "?" -> ' '; else -> null } ?: continue
                        append(digit)
                        if (grouped && p > 0 && p % 3 == 0 && digit != ' ') append(',')
                    }
                } else if (i < end) {
                    val rest = after.substring(parts.indexOf(i))
                    append(if (t.text == "0" || rest.any { it != '0' }) rest[0].toString() else if (t.text == "?") " " else "")
                } else if (i == lastDigit) {
                    append(kotlin.math.abs(power).toString().padStart((end until tokens.size).count { tokens[it].type == 'D' && tokens[it].text == "0" }, '0'))
                }
            }
        }
    }

    private fun lastDigitBefore(tokens: List<Token>, end: Int) = (0 until end).lastOrNull { tokens[it].type == 'D' } ?: -1

    private fun fraction(tokens: List<Token>, slash: Int, value: Decimal): String {
        // "# ?/?": the places right before the line belong to the fraction, others before them to the whole.
        var top = slash - 1
        while (top >= 0 && tokens[top].type != 'D') top--
        while (top > 0 && tokens[top - 1].type == 'D') top--
        val hasWhole = (0 until top).any { tokens[it].type == 'D' }
        var last = slash + 1
        while (last < tokens.size && (tokens[last].type == 'D' || tokens[last].text.toIntOrNull() != null)) last++
        val below = tokens.subList(slash + 1, last)
        val fixed = below.joinToString("") { it.text }.toIntOrNull()?.takeIf { it > 0 }
        val v = value.toDouble()
        val whole = if (hasWhole) kotlin.math.floor(v) else 0.0
        val rest = v - whole
        val candidates = if (fixed != null) fixed..fixed else 1..(TENS[below.size.coerceIn(1, 3)] - 1)
        val bottom = candidates.minByOrNull { d -> kotlin.math.abs(rest - Math.round(rest * d) / d.toDouble()) + d * 1e-12 } ?: 1
        val above = Math.round(rest * bottom)
        fun plain(n: Double) = "%.0f".format(Locale.US, n)
        val shown = when {
            !hasWhole -> "$above/$bottom"
            above == 0L -> plain(whole)
            above == bottom.toLong() -> plain(whole + 1)
            whole == 0.0 -> "$above/$bottom"
            else -> "${plain(whole)} $above/$bottom"
        }
        val first = tokens.indexOfFirst { it.type == 'D' }
        fun around(from: List<Token>) = from.joinToString("") { if (it.type == 'L') it.text else "" }
        return around(tokens.take(first)) + shown + around(tokens.drop(last))
    }

    // --- Dates ---

    private fun date(tokens: List<Token>, value: Double): String? {
        if (value < 0 || value >= 2_958_466) return null // up to the year 9999
        // ".00" behind the seconds are parts of a second.
        val point = tokens.indices.firstOrNull { tokens[it].type == '.' && tokens.getOrNull(it + 1)?.type == 'D' }
        val places = if (point == null) 0 else tokens.drop(point + 1).takeWhile { it.type == 'D' }.size.coerceAtMost(3)
        val unit = TENS[places].toLong()
        val all = Math.round(value * 86400 * unit)
        val seconds = all / unit
        val day = seconds / 86400
        val (h, m, s) = Triple(seconds / 3600 % 24, seconds / 60 % 60, seconds % 60)
        // Excel believes that 1900 had a February 29, day 60. So the weekdays before it are wrong, and day 0 is January 0.
        val early = !date1904 && day < 60
        val leap = !date1904 && day == 60L
        val at = if (date1904) LocalDate.of(1904, 1, 1).plusDays(day)
        else if (leap) LocalDate.of(1900, 2, 28) else LocalDate.of(1899, 12, if (early) 31 else 30).plusDays(if (early) maxOf(day, 1) else day)
        val dayOfMonth = if (leap) 29 else if (early && day == 0L) 0 else at.dayOfMonth
        val weekday = (if (date1904) LocalDate.of(1904, 1, 1) else LocalDate.of(1899, 12, 30)).plusDays(day).dayOfWeek
        val half = tokens.any { it.type == 'A' }
        val hour = if (half) (h + 11) % 12 + 1 else h
        fun two(n: Number) = n.toString().padStart(2, '0')
        return buildString {
            for ((i, t) in tokens.withIndex()) when (t.type) {
                'T' -> append(when (t.text) {
                    "yy", "y" -> two(at.year % 100)
                    "yyy", "yyyy" -> at.year
                    "m" -> at.monthValue
                    "mm" -> two(at.monthValue)
                    "mmm" -> at.month.getDisplayName(TextStyle.SHORT, Locale.US)
                    "mmmm" -> at.month.getDisplayName(TextStyle.FULL, Locale.US)
                    "mmmmm" -> at.month.name.take(1)
                    "d" -> dayOfMonth
                    "dd" -> two(dayOfMonth)
                    "ddd" -> weekday.getDisplayName(TextStyle.SHORT, Locale.US)
                    "dddd" -> weekday.getDisplayName(TextStyle.FULL, Locale.US)
                    "h" -> hour
                    "hh" -> two(hour)
                    "n" -> m
                    "nn" -> two(m)
                    "s" -> s
                    "ss" -> two(s)
                    "[h]" -> seconds / 3600
                    "[hh]" -> two(seconds / 3600)
                    "[m]" -> seconds / 60
                    "[mm]" -> two(seconds / 60)
                    "[s]", "[ss]" -> seconds
                    else -> ""
                })
                'A' -> append(if (t.text == "A/P") (if (h < 12) "A" else "P") else if (h < 12) "AM" else "PM")
                'D' -> if (point != null && i > point && i <= point + places) append((all % unit).toString().padStart(places, '0')[i - point - 1])
                '@' -> Unit
                else -> append(t.text)
            }
        }.trim()
    }

    // --- Reading the format ---

    private fun sections(code: String): List<Section> {
        val all = mutableListOf<Section>()
        var tokens = mutableListOf<Token>()
        var test: ((Double) -> Boolean)? = null
        fun close() {
            all += Section(minutes(tokens), test)
            tokens = mutableListOf()
            test = null
        }
        var i = 0
        while (i < code.length) {
            val c = code[i]
            val low = c.lowercaseChar()
            fun next(s: String) = code.startsWith(s, i, ignoreCase = true)
            when {
                c == ';' -> close()
                c == '"' -> {
                    val end = code.indexOf('"', i + 1).let { if (it < 0) code.length else it }
                    tokens += Token('L', code.substring(i + 1, end))
                    i = end
                }
                c == '\\' || c == '!' -> tokens += Token('L', code.getOrNull(++i)?.toString().orEmpty())
                c == '_' -> { tokens += Token('L', " "); i++ }
                c == '*' -> i++ // fills the cell with a letter
                c == '[' -> {
                    val end = code.indexOf(']', i).let { if (it < 0) code.length else it }
                    val inside = code.substring(i + 1, end)
                    when {
                        inside.lowercase().matches(Regex("h+|m+|s+")) -> tokens += Token('T', "[${inside.lowercase().take(2)}]")
                        inside.startsWith("$") -> tokens += Token('L', inside.drop(1).substringBefore('-'))
                        else -> test(inside)?.let { test = it }
                    }
                    i = end
                }
                next("General") -> { tokens += Token('G', ""); i += 6 }
                next("AM/PM") -> { tokens += Token('A', ""); i += 4 }
                next("A/P") -> { tokens += Token('A', "A/P"); i += 2 }
                low == 'e' && code.getOrNull(i + 1).let { it == '+' || it == '-' } -> tokens += Token('E', code[++i].toString())
                low in "ymdhs" -> {
                    var end = i
                    while (end < code.length && code[end].lowercaseChar() == low) end++
                    tokens += Token('T', low.toString().repeat((end - i).coerceAtMost(if (low == 'm') 5 else if (low in "hs") 2 else 4)))
                    i = end - 1
                }
                c in "0#?" -> tokens += Token('D', c.toString())
                c in ".,%/@" -> tokens += Token(c, c.toString())
                else -> tokens += Token('L', c.toString())
            }
            i++
        }
        close()
        return all
    }

    private fun test(inside: String): ((Double) -> Boolean)? {
        val sign = inside.takeWhile { it in "<>=" }
        val than = inside.drop(sign.length).trim().toDoubleOrNull() ?: return null
        return when (sign) {
            "<" -> { v -> v < than }
            "<=" -> { v -> v <= than }
            ">" -> { v -> v > than }
            ">=" -> { v -> v >= than }
            "=" -> { v -> v == than }
            "<>" -> { v -> v != than }
            else -> null
        }
    }

    /** An m next to hours or seconds means minutes; those are called n here. */
    private fun minutes(tokens: List<Token>): List<Token> {
        val times = tokens.filter { it.type == 'T' }
        return tokens.map { t ->
            if (t.type != 'T' || t.text != "m" && t.text != "mm") return@map t
            val i = times.indexOf(t)
            val isTime = times.getOrNull(i - 1)?.text?.contains('h') == true || times.getOrNull(i + 1)?.text?.contains('s') == true
            if (isTime) Token('T', t.text.replace('m', 'n')) else t
        }
    }
}
