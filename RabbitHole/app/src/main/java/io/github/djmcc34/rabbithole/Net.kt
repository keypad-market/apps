package io.github.djmcc34.rabbithole

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

private const val LARGEST = 12_000_000

class Stopped : IOException()

/** Questions that belong together, such as those for one article, so that they can be stopped together. */
class Asking {
    private val open = HashSet<HttpURLConnection>()
    private var stopped = false

    @Synchronized fun start(connection: HttpURLConnection) { if (stopped) throw Stopped() else open += connection }
    @Synchronized fun end(connection: HttpURLConnection) { open -= connection }
    @Synchronized fun check() { if (stopped) throw Stopped() }

    /** Closing may touch the network, so not on the main thread. */
    fun stop() {
        val all = synchronized(this) { stopped = true; open.toList() }
        if (all.isNotEmpty()) Thread { all.forEach { it.disconnect() } }.start()
    }
}

/** The only place with a connection. [agent] is what Wikimedia asks for: name, version and a page about the app. */
class Net(private val agent: String) {
    val received = AtomicLong() // bytes, as they came over the air

    fun get(url: String, asking: Asking): ByteArray {
        val connection = URL(url).openConnection() as? HttpsURLConnection ?: throw IOException("not https")
        asking.start(connection)
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", agent)
            connection.setRequestProperty("Accept-Encoding", "gzip")
            when (val code = connection.responseCode) {
                200 -> Unit
                404 -> throw Missing()
                429, 503 -> throw Busy(connection.getHeaderField("Retry-After")?.toIntOrNull()?.coerceIn(1, 3600) ?: 5)
                else -> throw BadAnswer("HTTP $code")
            }
            val counted = object : InputStream() {
                private val from = connection.inputStream
                override fun read() = from.read().also { if (it >= 0) received.incrementAndGet() }
                override fun read(b: ByteArray, off: Int, len: Int) = from.read(b, off, len).also { if (it > 0) received.addAndGet(it.toLong()) }
            }
            val stream = if (connection.contentEncoding == "gzip") GZIPInputStream(counted, 8192) else counted
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16384)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                asking.check()
                out.write(buffer, 0, n)
                if (out.size() > LARGEST) throw BadAnswer("too long")
            }
            stream.close() // and not disconnect: the next question can use the same connection
            return out.toByteArray()
        } catch (e: IOException) {
            connection.disconnect()
            asking.check() // a stopped connection fails in many ways
            throw e
        } finally {
            asking.end(connection)
        }
    }

    fun text(url: String, asking: Asking) = String(get(url, asking))
}
