package io.github.djmcc34.rabbithole

import java.io.File
import java.util.zip.GZIPInputStream

/** Real answers of Wikipedia from December 2026: NAME_SECTION, and full_full is a whole article. */
object Answers {
    val names = File(javaClass.getResource("/answers")!!.toURI()).list()!!.map { it.removeSuffix(".json.gz") }.sorted()
    fun text(name: String) = GZIPInputStream(javaClass.getResourceAsStream("/answers/$name.json.gz")!!).bufferedReader().use { it.readText() }
    private val read = HashMap<String, List<Block>>()
    fun blocks(name: String) = read.getOrPut(name) { readPart(text(name)) }
}
