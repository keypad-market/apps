package io.github.djmcc34.ziptie

import android.content.ActivityNotFoundException
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/** Lets another app read one file. Android only lets it use the addresses that [openElsewhere] gave it. */
class OpenProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        return ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
        val file = File(uri.path!!)
        val asked = columns ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(asked, 1).apply {
            addRow(asked.map {
                when (it) {
                    OpenableColumns.DISPLAY_NAME -> file.name
                    OpenableColumns.SIZE -> file.length()
                    else -> null
                }
            })
        }
    }

    override fun getType(uri: Uri) = typeOf(uri.path!!)
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
}

private fun typeOf(name: String) = when (val ending = name.substringAfterLast('.', "").lowercase()) {
    "md" -> "text/markdown"
    else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ending) ?: "application/octet-stream"
}

private val APPS = setOf("apk", "apks", "apkm", "xapk", "aab")

/** Apps are never opened: that would install them. */
fun isApp(name: String) = ending(name) in APPS

/** False when no app can open it. */
fun openElsewhere(context: Context, file: File): Boolean {
    val uri = Uri.Builder().scheme("content").authority(context.packageName + ".open").path(file.path).build()
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, typeOf(file.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
