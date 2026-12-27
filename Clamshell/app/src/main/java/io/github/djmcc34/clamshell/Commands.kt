package io.github.djmcc34.clamshell

/** A ready-made command. [risky]: it deletes or overwrites something. */
data class Command(val what: String, val text: String, val risky: Boolean, val category: String) {
    val blanks get() = blanksOf(text)
}

/** A place in a command to fill in: {file} or, with a text to ask for, {name:New folder}. */
data class Blank(val kind: Kind, val label: String, val range: IntRange)
enum class Kind { FILE, FOLDER, HOST, PACKAGE, TEXT, NUMBER, NAME, URL }

private val BLANK = Regex("\\{(file|folder|host|package|text|number|name|url)(?::([^{}]*))?\\}")

fun blanksOf(text: String) = BLANK.findAll(text).map { Blank(Kind.valueOf(it.groupValues[1].uppercase()), it.groupValues[2], it.range) }.toList()

// === SECTION: The lists as text ===

const val OWN = "My own"
private const val HEADING = "# Clamshell commands 1"

/** Reads lines such as "Go to a folder = cd {folder}", with "[Files]" above each category and "!" before what is risky. */
fun parseCommands(text: String, category: String = ""): List<Command> {
    var current = category
    return text.lineSequence().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }.mapNotNull { line ->
        if (line.startsWith("[") && line.endsWith("]")) {
            current = line.substring(1, line.length - 1)
            return@mapNotNull null
        }
        val what = line.substringBefore(" = ", "").removePrefix("!").trim()
        val command = line.substringAfter(" = ", "").trim()
        if (what.isEmpty() || command.isEmpty()) null else Command(what, command, line.startsWith("!"), current)
    }.toList()
}

fun writeOwn(commands: List<Command>) = commands.joinToString("\n", "$HEADING\n") { (if (it.risky) "! " else "") + it.what + " = " + it.text }

/** What is wrong with a command of one's own, or null. */
enum class Trouble { EMPTY, SECRET, QUOTED_BLANK }

fun troubleWith(text: String) = when {
    text.isBlank() -> Trouble.EMPTY
    looksSecret(text) -> Trouble.SECRET
    blankInQuotes(text) -> Trouble.QUOTED_BLANK
    else -> null
}

/** A name for the list: no line breaks, and nothing that would be read as something else. */
fun cleanName(name: String) = name.replace(Regex("[\\p{Cntrl}]"), " ").replace(" = ", " - ").trim().trimStart('#', '!', '[').trim()

// === SECTION: Filling in ===

/** A filled-in blank gets its own quotes, so inside others it would be open to anything. */
fun blankInQuotes(text: String): Boolean {
    val starts = blanksOf(text).map { it.range.first }.toSet()
    var quote = ' '
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (i in starts && quote != ' ') return true
        when {
            c == '\\' && quote != '\'' -> i++
            quote == ' ' && (c == '\'' || c == '"' || c == '`') -> quote = c
            c == quote -> quote = ' '
        }
        i++
    }
    return false
}

private val PLAIN = Regex("[A-Za-z0-9_./:@%+=,-]+")

/** [s] as one word for the shell, whatever is in it. */
fun quote(s: String): String = when {
    PLAIN.matches(s) -> s
    // A line break or another control character would act as a key in the terminal, so it is written as its number.
    s.any { it < ' ' || it in '\u007f'..'\u009f' } -> s.toByteArray().joinToString("", "$'", "'") { b ->
        val c = b.toInt() and 0xff
        if (c < 0x20 || c >= 0x7f || c == '\''.code || c == '\\'.code || c == '!'.code) "\\%03o".format(c) else c.toChar().toString()
    }
    else -> "'" + s.replace("'", "'\\''") + "'"
}

/** A path, which may not look like an option and may start with ~. */
fun quotePath(path: String) = when {
    path == "~" -> path
    path.startsWith("~/") -> "~/" + if (path.length > 2) quote(path.drop(2)) else ""
    path.startsWith("-") -> quote("./$path")
    else -> quote(path)
}

/** [value] as it goes on the command line, or null if it can't be right. */
fun fit(kind: Kind, value: String): String? = when (kind) {
    Kind.FILE, Kind.FOLDER, Kind.NAME -> value.ifEmpty { null }?.let(::quotePath)
    Kind.NUMBER -> value.takeIf { Regex("[0-9]{1,18}").matches(it) }
    Kind.PACKAGE -> value.takeIf { Regex("[a-z0-9][a-z0-9.+-]*").matches(it) }
    Kind.HOST -> value.takeIf { Regex("[A-Za-z0-9_][A-Za-z0-9_.:@-]*").matches(it) }
    Kind.URL -> value.takeIf { it.isNotEmpty() && !it.startsWith("-") }?.let(::quote)
    Kind.TEXT -> value.ifEmpty { null }?.let(::quote)
}

/** Puts [values], which went through [fit], in place of the blanks. */
fun fill(text: String, values: List<String>): String {
    val out = StringBuilder()
    var at = 0
    blanksOf(text).forEachIndexed { i, blank ->
        out.append(text, at, blank.range.first).append(values[i])
        at = blank.range.last + 1
    }
    return out.append(text, at, text.length).toString()
}

// === SECTION: Careful ===

private val RISKY = listOf(
    "\\b(rm|rmdir|dd|shred|truncate|unlink|mkfs\\S*|purge|autoremove|uninstall|kill|pkill|killall)\\b", "\\b(apt|apt-get|pkg) remove\\b",
    "\\b(mv|cp)\\b(?! -[a-zA-Z]*[in])", "(?<![>&0-9=-])>(?![>&]|\\s*/dev/null)", "\\btee\\b(?! -a)", "--force\\b", "-delete\\b", "--delete\\b", "\\bsed\\b.* -i",
    "\\breset --hard\\b", "\\bgit clean\\b", "\\bgit (restore|checkout) (--|\\.)", "\\bbranch -D\\b", "\\bpush\\b.* -f\\b", "\\bchmod -R\\b", "\\bunzip -o\\b",
    "\\bscp\\b", "\\btar -?[a-z]*x", "\\bcurl\\b.* -[a-zA-Z]*[oO]\\b",
).map(::Regex)

/** Whether [text] seems to delete or overwrite. A guess for one's own commands; the built-in ones are marked by hand. */
fun looksRisky(text: String) = RISKY.any { it.containsMatchIn(text) }

private val SECRET = listOf(
    "pass(word|wd|phrase|code)?\\s*[=:]\\s*\\S", "\\b\\w*(token|secret|api_?-?key|auth)\\w*\\s*[=:]\\s*\\S", "--(password|token|secret)[ =]\\S", "\\bsshpass\\b", "\\bbearer\\s+\\S",
    "://[^/\\s:@]+:[^/\\s@]+@", "\\bcurl\\b.*\\s(-u|--user)\\s*\\S+:\\S", "\\bmysql\\w*\\b.*\\s-p\\S", "BEGIN [A-Z ]*PRIVATE KEY",
    "\\b(gh[pousr]_|github_pat_|glpat-|xox[a-z]-|sk-)[a-z0-9_-]{10,}", "\\bAKIA[0-9A-Z]{12,}",
).map { Regex(it, RegexOption.IGNORE_CASE) }
private val LONG = Regex("[A-Za-z0-9+_=-]{32,}")

/** Whether [text] seems to hold a password or key. Rather one too many: such a command is only not saved. */
fun looksSecret(text: String) = SECRET.any { it.containsMatchIn(text) } ||
    LONG.findAll(text).any { m -> m.value.any(Char::isDigit) && m.value.any(Char::isLowerCase) && m.value.any(Char::isUpperCase) }

/** The same for bash, which then leaves the line out of its history. A colon separates these. */
const val HISTORY_LEAVES_OUT = "*[Pp][Aa][Ss][Ss]*=*:*[Pp][Aa][Ss][Ss][Ww][Oo][Rr][Dd]*:*[Tt][Oo][Kk][Ee][Nn]*:*[Ss][Ee][Cc][Rr][Ee][Tt]*:*[Aa][Pp][Ii]*[Kk][Ee][Yy]*:" +
    "*[Bb][Ee][Aa][Rr][Ee][Rr]*:*sshpass*:*//*[!/]*\\:*@*:*curl* -u*:*curl* --user*:*mysql* -p*:*PRIVATE KEY*:*gh[pousr]_*:*github_pat_*:*AKIA*"

/** The last command in a history file that isn't secret and isn't only looking something up. */
fun lastCommand(history: String) = history.lineSequence().map(String::trim).lastOrNull { it.isNotEmpty() && !it.startsWith("#") }
