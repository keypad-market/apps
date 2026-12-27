package io.github.djmcc34.clamshell

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SetupTest {
    @get:Rule val folder = TemporaryFolder()

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> for ((name, text) in files) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()) } }
    }.toByteArray()

    @Test fun unpacking() {
        val links = ArrayList<Pair<String, String>>()
        val to = File(folder.root, "usr")
        unpack(zip("bin/bash" to "x", "etc/motd" to "hi", "SYMLINKS.txt" to "bash←./bin/sh\n/data/x/y←./lib/z\n").inputStream(), to, { target, path -> links += target to File(path).relativeTo(to).invariantSeparatorsPath })
        assertEquals("hi", File(to, "etc/motd").readText())
        assertEquals(listOf("bash" to "bin/sh", "/data/x/y" to "lib/z"), links)
        assertNull(parseLink("no arrow"))
        assertTrue(isProgram("bin/ls") && isProgram("libexec/x") && !isProgram("etc/x"))
    }

    @Test fun paths() {
        assertEquals("$THEIR_FILES/home/a", toShell("/data/user/0/x/files/home/a", "/data/user/0/x/files"))
        assertEquals("/data/user/0/x/files2", toShell("/data/user/0/x/files2", "/data/user/0/x/files"))
        for (path in listOf("/data/user/0/x/files", "/data/user/0/x/files/a b", "/sdcard/x")) assertEquals(path, fromShell(toShell(path, "/data/user/0/x/files"), "/data/user/0/x/files"))
    }

    @Test fun nothingOutsideTheFolder() {
        for (bad in listOf(zip("../x" to "x", "SYMLINKS.txt" to "a←./b\n"), zip("SYMLINKS.txt" to "a←./../../b\n"), zip("bin/x" to "x")))
            assertThrows(IOException::class.java) { unpack(bad.inputStream(), File(folder.root, "usr"), { _, _ -> }) }
        assertFalse(File(folder.root, "x").exists())
    }

    // === A server that can break off ===

    private val content = ByteArray(300_000) { (it * 7 % 251).toByte() }
    private val asked = ArrayList<String?>()
    private var breakAfter = Int.MAX_VALUE
    private var ranges = true
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val range = x.requestHeaders.getFirst("Range")
            asked += range
            val from = if (ranges) range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0 else 0
            when {
                x.requestURI.path == "/missing" -> x.sendResponseHeaders(404, -1)
                from >= content.size -> x.sendResponseHeaders(416, -1)
                else -> {
                    x.sendResponseHeaders(if (from > 0) 206 else 200, (content.size - from).toLong())
                    x.responseBody.write(content, from, minOf(content.size - from, breakAfter))
                }
            }
            x.close()
        }
        start()
    }

    @After fun stop() = server.stop(0)

    private val sum by lazy { sha256(folder.newFile().apply { writeBytes(content) }) }
    private fun get(to: File, path: String = "/a", sum: String = this.sum, stopped: () -> Boolean = { false }) =
        download("http://127.0.0.1:${server.address.port}$path", sum, to, stopped, { URL(it).openConnection() as HttpURLConnection }) { _, _ -> }

    @Test fun goesOnWhereItBroke() {
        val to = File(folder.root, "a.zip")
        breakAfter = 100_000
        assertThrows(IOException::class.java) { get(to) }
        val had = to.length()
        assertTrue("$had", had in 1..100_000)
        breakAfter = Int.MAX_VALUE
        get(to)
        assertArrayEquals(content, to.readBytes())
        assertEquals("bytes=$had-", asked.last())
        get(to) // complete already
        assertArrayEquals(content, to.readBytes())
    }

    @Test fun startsAgainWhenTheServerCantGoOn() {
        ranges = false
        val to = File(folder.root, "a.zip").apply { writeBytes(ByteArray(500)) }
        get(to)
        assertArrayEquals(content, to.readBytes())
    }

    @Test fun wrongFilesAreThrownAway() {
        val to = File(folder.root, "a.zip")
        assertThrows(Damaged::class.java) { get(to, sum = "00") }
        assertFalse(to.exists())
        assertThrows(IOException::class.java) { get(to, "/missing") }
        assertThrows(Stopped::class.java) { get(to, stopped = { true }) }
    }

    @Test fun onlyEncrypted() {
        assertThrows(ClassCastException::class.java) { download("http://127.0.0.1:${server.address.port}/a", sum, File(folder.root, "b"), { false }) { _, _ -> } }
    }
}
