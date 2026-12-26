package io.github.djmcc34.mailslot

import android.content.ContentValues
import android.content.Context
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream

/** Gmail and Yahoo take 25 MB for a message, and packing files for mailing makes them 37% bigger. See docs/notes.md. */
const val MAX_FILES = 17L * 1024 * 1024

/** The name comes from a stranger, so nothing in it may point to another folder. The ending is kept. The disk allows 255 bytes. */
fun safeName(name: String): String {
    val clean = name.map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '_' else it }.joinToString("").trim(' ', '.').ifEmpty { "file" }
    val ending = clean.substringAfterLast('.', "").take(10)
    return if (clean.length <= 80) clean else clean.take(69 - ending.length) + if (ending.isEmpty()) "" else ".$ending"
}

/** A file without a name is listed by its type, such as "image/png". */
fun typeOf(name: String): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
        ?: name.takeIf { Regex("[\\w.+-]+/[\\w.+-]+").matches(it) } ?: "application/octet-stream"

class TooBigException : IOException()

/** Copies what another app offers, if it isn't more than [room], and tells its name. */
fun takeFile(context: Context, uri: Uri, room: Long): Pair<File, String> {
    // Anything else could point to this app's own files.
    if (uri.scheme != "content") throw FileNotFoundException()
    val files = context.contentResolver
    var name = files.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
    if ('.' !in name) MimeTypeMap.getSingleton().getExtensionFromMimeType(files.getType(uri))?.let { name = name.ifEmpty { "file" } + ".$it" }
    val copy = File.createTempFile("add", null, context.cacheDir)
    try {
        (files.openInputStream(uri) ?: throw FileNotFoundException()).use { input ->
            copy.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var left = room
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    left -= n
                    if (left < 0) throw TooBigException()
                    out.write(buffer, 0, n)
                }
            }
        }
        return copy to name
    } catch (e: Throwable) {
        copy.delete()
        throw e
    }
}

private val PLACE = ExifInterface::class.java.fields.filter { it.name.startsWith("TAG_GPS_") }.map { it.get(null) as String }

/** Takes the place where a picture was taken out of it. True if a place is still in there: some kinds, such as videos, can't be changed. */
fun keepsPlace(file: File, name: String): Boolean = try {
    val type = typeOf(name)
    when {
        type.startsWith("video/") -> MediaMetadataRetriever().run {
            setDataSource(file.path)
            val place = extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
            release()
            place != null
        }
        type.startsWith("image/") && hasPlace(file) -> {
            removePlace(file)
            hasPlace(file)
        }
        else -> false
    }
} catch (_: IOException) { // not really a picture
    false
} catch (_: RuntimeException) { // not really a video
    false
}

private fun removePlace(file: File) = try {
    ExifInterface(file).run {
        PLACE.forEach { setAttribute(it, null) }
        saveAttributes()
    }
} catch (_: IOException) { // a kind that Android can't write
}

private fun hasPlace(file: File) = ExifInterface(file).run {
    PLACE.any { getAttribute(it) != null } || getAttributeBytes(ExifInterface.TAG_XMP)?.let { "GPSL" in String(it) } == true
}

/** Saves to the phone's Downloads, which needs no permission. The file only shows up there once it is complete. */
fun saveDownload(context: Context, name: String, write: (OutputStream) -> Unit): Uri {
    val files = context.contentResolver
    fun <T : Any> disk(action: () -> T?): T = try {
        action()
    } catch (e: IOException) {
        throw SaveException(e)
    } catch (e: IllegalStateException) {
        throw SaveException(e)
    } ?: throw SaveException(null)

    val file = disk {
        files.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName(name))
            put(MediaStore.Downloads.MIME_TYPE, typeOf(name))
            put(MediaStore.Downloads.IS_PENDING, 1)
        })
    }
    try {
        val stream = object : FilterOutputStream(disk { files.openOutputStream(file) }) {
            override fun write(b: ByteArray, off: Int, len: Int) = disk { out.write(b, off, len) }
            override fun close() = disk { super.close() }
        }
        stream.use(write)
        disk { files.update(file, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) }
        return file
    } catch (e: Throwable) {
        files.delete(file, null, null)
        throw e
    }
}
