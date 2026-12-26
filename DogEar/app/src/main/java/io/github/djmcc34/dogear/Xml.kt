package io.github.djmcc34.dogear

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** The file unpacks to more than any real document. */
class TooLarge : IOException()

/** Not a sound file, or one with tricks in it. */
class Damaged(cause: Throwable? = null) : IOException(cause)

class Stopped : IOException()

/** The parts of an Office file. All of them together may unpack to [limit] bytes: a tiny file can hold endless zeros. */
class Parts(val open: () -> InputStream, private val limit: Long = 300L shl 20, private val stopped: () -> Boolean = { false }) {
    private class Limited(from: InputStream, var left: Long, val stopped: () -> Boolean) : FilterInputStream(from) {
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { if (it > 0) count(it) }
        override fun close() = Unit // the zip goes on

        private fun count(n: Int) {
            left -= n
            if (left < 0) throw TooLarge()
            if (stopped()) throw Stopped()
        }
    }

    /** Goes through the parts in their order until [use] says that it has enough. */
    fun each(use: (name: String, content: InputStream) -> Boolean) {
        ZipInputStream(open().buffered()).use { zip ->
            val limited = Limited(zip, limit, stopped)
            val skip = ByteArray(1 shl 14)
            var entries = 0
            while (true) {
                val entry: ZipEntry = zip.nextEntry ?: break
                if (++entries > 20_000) throw TooLarge()
                if (use(entry.name.trimStart('/'), limited)) return
                while (limited.read(skip, 0, skip.size) >= 0) Unit // counted, unlike what the zip skips by itself
            }
        }
    }
}

/** Reads XML piece by piece. [H] gets names without their prefix. */
abstract class Handler : DefaultHandler2() {
    // Office files never have these. In others they load files from elsewhere or grow without end.
    override fun startDTD(name: String?, publicId: String?, systemId: String?) = throw SAXException("DOCTYPE")
    override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?) = throw SAXException("entity")
    override fun resolveEntity(publicId: String?, systemId: String?) = throw SAXException("entity")

    abstract fun start(name: String, a: Attributes)
    open fun end(name: String) = Unit

    override fun startElement(uri: String?, localName: String, qName: String?, attributes: Attributes) = start(localName, attributes)
    override fun endElement(uri: String?, localName: String, qName: String?) = end(localName)
}

/** An attribute by its name without prefix. */
operator fun Attributes.get(name: String): String? {
    for (i in 0 until length) if (getLocalName(i) == name) return getValue(i)
    return null
}

fun InputStream.xml(handler: Handler) {
    try {
        val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
        parser.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        parser.parse(InputSource(this), handler)
    } catch (e: SAXException) {
        throw (e.exception as? IOException) ?: Damaged(e)
    }
}
