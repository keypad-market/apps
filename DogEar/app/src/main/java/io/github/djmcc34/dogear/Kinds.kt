package io.github.djmcc34.dogear

/** What the app can show. [Book.type] is the ending of its file. */
enum class Kind { PDF, PICTURE, TEXT, WORD, TABLE }

val TYPES = mapOf(
    "pdf" to Kind.PDF, "jpg" to Kind.PICTURE, "png" to Kind.PICTURE, "webp" to Kind.PICTURE,
    "docx" to Kind.WORD, "txt" to Kind.TEXT, "md" to Kind.TEXT, "csv" to Kind.TABLE, "xlsx" to Kind.TABLE,
)

/** Why a file can't be opened. */
enum class Refusal { OLD_WORD, OLD_EXCEL, OLD_OFFICE, PASSWORD, UNKNOWN }

class Refused(val why: Refusal) : Exception()

private fun ByteArray.starts(vararg bytes: Int) = bytes.indices.all { it < size && this[it] == bytes[it].toByte() }

/**
 * The type of a file by its first bytes, [start], and only then by its name: names lie, and other apps don't always give one.
 * Throws [Refused] when the app can't show it.
 */
fun typeOf(start: ByteArray, ending: String): String {
    val head = start.toString(Charsets.ISO_8859_1)
    return when {
        start.starts(0xFF, 0xD8, 0xFF) -> "jpg"
        start.starts(0x89, 'P'.code, 'N'.code, 'G'.code) -> "png"
        head.startsWith("RIFF") && head.startsWith("WEBP", 8) -> "webp"
        start.starts('P'.code, 'K'.code, 3, 4) -> when (ending) {
            "docx", "docm", "dotx", "dotm" -> "docx"
            "xlsx", "xlsm", "xltx", "xltm" -> "xlsx"
            else -> throw Refused(Refusal.UNKNOWN)
        }
        // The container of the old Office files. New ones are wrapped in it when they have a password.
        start.starts(0xD0, 0xCF, 0x11, 0xE0) -> throw Refused(when (ending) {
            "doc", "dot" -> Refusal.OLD_WORD
            "xls", "xlt" -> Refusal.OLD_EXCEL
            "docx", "docm", "xlsx", "xlsm" -> Refusal.PASSWORD
            else -> Refusal.OLD_OFFICE
        })
        "%PDF" in head -> "pdf" // the standard allows some other bytes before the mark
        head.startsWith("{\\rtf") || !isText(start) -> throw Refused(Refusal.UNKNOWN)
        ending == "md" || ending == "markdown" -> "md"
        ending == "csv" -> "csv"
        else -> "txt"
    }
}

/** Programs' files are full of zeros and control characters. */
private fun isText(start: ByteArray): Boolean {
    if (encodingOf(start).startsWith("UTF-16")) return true
    return start.count { it in 0..8 || it in 14..26 || it in 28..31 } <= start.size / 100
}

/** The encodings to choose from when the guess is wrong. */
val ENCODINGS = listOf("UTF-8", "UTF-16LE", "UTF-16BE", "windows-1252", "windows-1250", "windows-1251", "windows-1253", "windows-1255")

/** Guesses the encoding from the first part of a file. */
fun encodingOf(start: ByteArray): String {
    if (start.starts(0xEF, 0xBB, 0xBF)) return "UTF-8"
    if (start.starts(0xFF, 0xFE)) return "UTF-16LE"
    if (start.starts(0xFE, 0xFF)) return "UTF-16BE"
    // Without a mark: every other byte of western text is zero then.
    val pairs = start.size / 2
    if (pairs > 0) {
        if ((0 until pairs).count { start[2 * it + 1].toInt() == 0 && start[2 * it].toInt() != 0 } > pairs * 0.6) return "UTF-16LE"
        if ((0 until pairs).count { start[2 * it].toInt() == 0 && start[2 * it + 1].toInt() != 0 } > pairs * 0.6) return "UTF-16BE"
    }
    return if (isUtf8(start)) "UTF-8" else "windows-1252"
}

private fun isUtf8(data: ByteArray): Boolean {
    var i = 0
    while (i < data.size) {
        val b = data[i++].toInt() and 255
        val more = when (b) {
            in 0..0x7F -> 0
            in 0xC2..0xDF -> 1
            in 0xE0..0xEF -> 2
            in 0xF0..0xF4 -> 3
            else -> return false
        }
        repeat(more) {
            if (i == data.size) return true // cut off in the middle of a letter
            if (data[i++].toInt() and 0xC0 != 0x80) return false
        }
    }
    return true
}
