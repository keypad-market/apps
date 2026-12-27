package io.github.djmcc34.rabbithole

/** Reads JSON into maps, lists, strings, numbers (Double), booleans and null. org.json doesn't work in the tests. */
fun parseJson(text: String): Any? = JsonReader(text).whole()

class BadAnswer(message: String) : java.io.IOException(message)

private class JsonReader(private val s: String) {
    private var at = 0

    fun whole(): Any? {
        val value = value(0)
        space()
        if (at != s.length) bad()
        return value
    }

    private fun bad(): Nothing = throw BadAnswer("bad JSON at $at")
    private fun space() { while (at < s.length && s[at] <= ' ') at++ }
    private fun take(c: Char): Boolean { space(); return (at < s.length && s[at] == c).also { if (it) at++ } }
    private fun word(w: String) { if (s.startsWith(w, at)) at += w.length else bad() }

    private fun value(depth: Int): Any? {
        space()
        if (at >= s.length || depth > 100) bad()
        return when (s[at]) {
            '"' -> string()
            '{' -> {
                at++
                val map = HashMap<String, Any?>()
                if (!take('}')) {
                    do {
                        space()
                        val key = string()
                        if (!take(':')) bad()
                        map[key] = value(depth + 1)
                    } while (take(','))
                    if (!take('}')) bad()
                }
                map
            }
            '[' -> {
                at++
                val list = ArrayList<Any?>()
                if (!take(']')) {
                    do list += value(depth + 1) while (take(','))
                    if (!take(']')) bad()
                }
                list
            }
            't' -> { word("true"); true }
            'f' -> { word("false"); false }
            'n' -> { word("null"); null }
            else -> {
                val from = at
                while (at < s.length && s[at] in "+-.eE0123456789") at++
                s.substring(from, at).toDoubleOrNull() ?: bad()
            }
        }
    }

    private fun string(): String {
        if (at >= s.length || s[at] != '"') bad()
        at++
        val out = StringBuilder()
        while (true) {
            var end = at
            while (end < s.length && s[end] != '"' && s[end] != '\\') end++
            if (end >= s.length) bad()
            out.append(s, at, end)
            at = end + 1
            if (s[end] == '"') return out.toString()
            if (at >= s.length) bad()
            when (val c = s[at++]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                'b' -> out.append('\b')
                'f' -> out.append('\u000c')
                'u' -> {
                    out.append((if (at + 4 <= s.length) s.substring(at, at + 4).toIntOrNull(16) else null)?.toChar() ?: bad())
                    at += 4
                }
                else -> out.append(c)
            }
        }
    }
}
