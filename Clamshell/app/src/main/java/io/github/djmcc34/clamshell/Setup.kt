package io.github.djmcc34.clamshell

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

/** The folder Termux's programs are built to live in. proot shows them ours under this name. */
const val THEIR_FILES = "/data/data/com.termux/files"

/** A path in our folder [ours] as programs under proot know it, and back. Others are the same on both sides. */
fun toShell(path: String, ours: String) = if (path == ours || path.startsWith("$ours/")) THEIR_FILES + path.substring(ours.length) else path
fun fromShell(path: String, ours: String) = if (path == THEIR_FILES || path.startsWith("$THEIR_FILES/")) ours + path.substring(THEIR_FILES.length) else path

/** One line of the archive's SYMLINKS.txt, "target←./path", as path to target. */
fun parseLink(line: String): Pair<String, String>? {
    val (target, path) = line.split("←").takeIf { it.size == 2 } ?: return null
    return path.removePrefix("./") to target
}

/** Which files Termux's own installer makes executable. */
fun isProgram(name: String) = name.startsWith("bin/") || name.startsWith("libexec") || name.startsWith("lib/apt/apt-helper") || name.startsWith("lib/apt/methods") ||
    name == "etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"

/** Unpacks Termux's first packages into the empty folder [to]. [link] makes a symbolic link: target, path. */
fun unpack(archive: InputStream, to: File, link: (String, String) -> Unit, progress: (Int) -> Unit = {}) {
    val root = to.canonicalPath + File.separator
    fun inside(name: String) = File(to, name).also { if (!it.canonicalPath.startsWith(root)) throw IOException("Outside the folder: $name") }
    val links = ArrayList<Pair<String, String>>()
    var files = 0
    ZipInputStream(archive.buffered(1 shl 16)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.name == "SYMLINKS.txt") {
                zip.bufferedReader().lineSequence().filter { it.isNotEmpty() }.forEach { links += parseLink(it) ?: throw IOException("A bad link: $it") }
                continue
            }
            val file = inside(entry.name)
            if (entry.isDirectory) {
                file.mkdirs()
                continue
            }
            file.parentFile?.mkdirs()
            file.outputStream().use { zip.copyTo(it, 1 shl 16) }
            if (isProgram(entry.name)) file.setExecutable(true, true)
            progress(++files)
        }
    }
    if (links.isEmpty()) throw IOException("No links in the archive")
    for ((path, target) in links) {
        val file = inside(path)
        file.parentFile?.mkdirs()
        link(target, file.path)
    }
}

class Stopped : IOException()
class Damaged : IOException()

/** Gets [url] into [to], going on where an earlier try ended. The file only counts when its SHA-256 is [sum]. */
fun download(
    url: String, sum: String, to: File, stopped: () -> Boolean, open: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpsURLConnection },
    progress: (Long, Long) -> Unit,
) {
    val have = to.length()
    val connection = open(url).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        if (have > 0) setRequestProperty("Range", "bytes=$have-")
    }
    try {
        val code = connection.responseCode
        if (code != 416) { // 416: it was already complete
            if (code != 200 && code != 206) throw IOException("The server answered $code")
            val goesOn = code == 206
            var done = if (goesOn) have else 0
            val total = done + connection.contentLengthLong.coerceAtLeast(0)
            FileOutputStream(to, goesOn).use { out ->
                val input = connection.inputStream
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    if (stopped()) throw Stopped()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    progress(done, total)
                }
            }
            if (done < total) throw IOException("The connection ended early")
        }
    } finally {
        connection.disconnect()
    }
    if (sha256(to) != sum) {
        to.delete()
        throw Damaged()
    }
}

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
