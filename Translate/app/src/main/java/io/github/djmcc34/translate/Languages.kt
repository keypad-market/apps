package io.github.djmcc34.translate

import java.io.File
import java.util.Locale

const val TO = "to" // from English to the language
const val FROM = "from"

/** One file of a model. The sizes are bytes, [md5] is that of the packed file. */
class Part(way: String, kind: String, val path: String, val packed: Long, val unpacked: Long, val md5: String) {
    val name = "$way.$kind"
}

/** A language with its models to and from English. */
class Language(val code: String, val name: String, val parts: List<Part>) {
    val download get() = parts.sumOf { it.packed }
    val size get() = parts.sumOf { it.unpacked }
    val locale: Locale = Locale.forLanguageTag(code.replace('_', '-'))
}

/** Reads assets/languages.txt, which tools/make_languages.py describes. */
fun parseLanguages(text: String): List<Language> {
    val found = ArrayList<Language>()
    var parts = ArrayList<Part>()
    for (line in text.lines()) {
        val f = line.split('\t')
        when (f[0]) {
            "L" -> found += Language(f[1], f[2], ArrayList<Part>().also { parts = it })
            "F" -> parts += Part(f[1], f[2], f[3], f[4].toLong(), f[5].toLong(), f[6])
        }
    }
    return found
}

/** The languages on the phone: a folder is there under its code only when it is complete. */
fun installed(all: List<Language>, root: File) = all.filter { File(root, it.code).isDirectory }
