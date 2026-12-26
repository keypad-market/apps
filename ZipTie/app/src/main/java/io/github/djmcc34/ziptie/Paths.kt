package io.github.djmcc34.ziptie

import java.io.File

/**
 * A name from an archive as a path of plain folder names, or null when it could lead anywhere else: "../x", "/x", "C:\x".
 * Every archive kind goes through here, and [place] checks once more.
 */
fun safePath(name: String): String? {
    val path = name.replace('\\', '/')
    if (path.startsWith("/") || path.length > 1024 || '\u0000' in path || Regex("^[A-Za-z]:").containsMatchIn(path)) return null
    val parts = path.split('/').filter { it.isNotEmpty() && it != "." }
    if (parts.isEmpty() || parts.any { it.trimEnd(' ', '.').isEmpty() || it.toByteArray().size > 240 }) return null
    return parts.joinToString("/")
}

private val NOT_IN_NAMES = Regex("[\\u0000-\\u001F\\u007F\"*:<>?|]")

/** The name on the phone: its storage doesn't take all characters. */
fun diskName(name: String) = name.replace(NOT_IN_NAMES, "_")

/** Where [path], a [safePath], goes in [folder]. */
fun place(folder: File, path: String): File {
    val file = File(folder, path.split('/').joinToString("/", transform = ::diskName))
    if (!file.canonicalPath.startsWith(folder.canonicalPath + File.separator)) throw Trouble(Why.DAMAGED, path)
    return file
}

/** [file], or when that exists the first free name like "map (2).pdf". */
fun free(file: File): File {
    if (!file.exists()) return file
    val dot = file.name.lastIndexOf('.').takeIf { it > 0 } ?: file.name.length
    return generateSequence(2) { it + 1 }
        .map { File(file.parentFile, file.name.substring(0, dot) + " ($it)" + file.name.substring(dot)) }.first { !it.exists() }
}

private val TAR_GZ = Regex("\\.tar\\.gz$", RegexOption.IGNORE_CASE)
private val PARTS = Regex("zip|tar|gz|tgz|rar|7z|\\d{3}|z\\d\\d|r\\d\\d")

/** What to show as the kind of a file. */
fun ending(name: String) = if (TAR_GZ.containsMatchIn(name)) "tar.gz" else name.substringAfterLast('.', "").lowercase()

fun isArchiveName(name: String) = ending(name) == "tar.gz" || PARTS.matches(ending(name))

/** The name of the folder for what is in the archive [name]. */
fun baseName(name: String) = if (TAR_GZ.containsMatchIn(name)) name.dropLast(7) else name.substringBeforeLast('.')

/** A line in the list of an archive's folder. A folder counts all files below it. */
class Node(val name: String, val path: String, val item: Item?, val files: Int, val size: Long) {
    val isFolder get() = item == null
}

/** Folders first, then by name. */
val BY_NAME = compareBy<Pair<Boolean, String>>({ !it.first }, { it.second.lowercase() })

/** What is directly in the folder [inside] of an archive, "" for the top. */
fun nodes(items: List<Item>, inside: String): List<Node> {
    val start = if (inside.isEmpty()) "" else "$inside/"
    val files = ArrayList<Node>()
    val folders = LinkedHashMap<String, Pair<Int, Long>>()
    for (item in items) {
        val path = item.path ?: continue
        if (!path.startsWith(start) || path.length == start.length) continue
        val name = path.substring(start.length).substringBefore('/')
        if (item.kind == Kind.FILE && start.length + name.length == path.length) files += Node(name, path, item, 1, item.size)
        else {
            val (n, size) = folders[name] ?: (0 to 0L)
            folders[name] = if (item.kind == Kind.FILE) n + 1 to size + maxOf(0, item.size) else n to size
        }
    }
    return (folders.map { (name, sum) -> Node(name, start + name, null, sum.first, sum.second) } + files)
        .sortedWith(compareBy(BY_NAME) { it.isFolder to it.name })
}

/** All items that belong to [nodes]. */
fun itemsOf(items: List<Item>, nodes: List<Node>): List<Item> {
    val files = nodes.mapNotNullTo(HashSet()) { it.item?.index }
    val folders = nodes.filter { it.isFolder }.map { it.path }
    return items.filter { item -> item.index in files || folders.any { item.path == it && item.kind == Kind.FOLDER || item.path!!.startsWith("$it/") } }
}
