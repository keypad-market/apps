package io.github.djmcc34.dogear

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.View
import android.view.WindowInsets
import android.webkit.MimeTypeMap
import android.widget.FrameLayout
import android.widget.Toast
import io.github.djmcc34.shared.tell
import kotlin.concurrent.thread

private const val FILE_MANAGER = "com.jrdcom.filemanager"
private val OTHER_ENDINGS = listOf("jpeg", "markdown", "docm", "xlsm")

class MainActivity : Activity() {
    private lateinit var books: Books
    private lateinit var files: FilesView
    private lateinit var reader: ReaderView
    private lateinit var text: TextReader
    private lateinit var table: TableReader

    /** A file that is being copied. */
    private class Copying(val dialog: AlertDialog) {
        @Volatile var stopped = false
    }

    private var copying: Copying? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        books = Books(this)
        files = FilesView(this, books, ::open, ::pick, ::finish)
        val settings = getSharedPreferences("settings", MODE_PRIVATE)
        reader = ReaderView(this, settings, ::save, ::orient, ::closeReader)
        text = TextReader(this, settings, ::save, ::orient, ::closeReader) { file, type ->
            reader.open(Book(0, "", file.length(), type), file) // not on the shelf
            show(reader)
        }
        table = TableReader(this, settings, ::save, ::orient, ::closeReader)
        setContentView(FrameLayout(this).apply {
            addView(files)
            addView(reader)
            addView(text)
            addView(table)
        })
        show(files)

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE

        // Not again when Android brings the app back.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) view(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        view(intent)
    }

    private fun view(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) intent.data?.let(::add)
    }

    override fun onPause() {
        super.onPause()
        text.remember()
        save()
    }

    override fun onDestroy() {
        super.onDestroy()
        copying?.stopped = true
        copying?.dialog?.dismiss()
        reader.stop()
        text.stop()
        table.stop()
    }

    private fun save() {
        if (!books.save()) Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show()
    }

    private fun show(view: View) {
        for (v in listOf(files, reader, text, table)) v.visibility = if (v == view) View.VISIBLE else View.GONE
        view.requestFocus()
        orient()
    }

    private fun orient() {
        val sideways = reader.visibility == View.VISIBLE && reader.wantsSideways || text.visibility == View.VISIBLE && text.wantsSideways ||
            table.visibility == View.VISIBLE && table.wantsSideways
        requestedOrientation = if (sideways) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    private fun open(book: Book) {
        books.shelf.books.remove(book)
        books.shelf.books.add(0, book)
        save()
        reader.stop()
        text.stop()
        table.stop()
        when (book.kind) {
            Kind.PDF, Kind.PICTURE -> {
                reader.open(book, books.file(book))
                show(reader)
            }
            Kind.TEXT, Kind.WORD -> {
                text.open(book, books.file(book), books.converted(book))
                show(text)
            }
            Kind.TABLE -> {
                table.open(book, books.file(book)) { books.converted(book, it) }
                show(table)
            }
        }
    }

    private fun closeReader(error: Int?) {
        val fromText = reader.visibility == View.VISIBLE && text.isOpen
        reader.stop()
        if (fromText) { // a picture in a Word file
            show(text)
            if (error != null) tell(this, getString(R.string.picture_broken))
            return
        }
        text.stop()
        table.stop()
        save()
        files.toTop()
        show(files)
        if (error == null) return
        // A new file that can't be opened never will be, so its copy only takes space.
        books.shelf.books.firstOrNull()?.let { if (it.pages == 0) books.remove(it) }
        tell(this, getString(error))
    }

    /** The phone's file manager gives one file, so the app needs no permission for the others. Its lists of only one kind are empty. */
    private fun pick() {
        val get = Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(Intent(get).setPackage(FILE_MANAGER), 0)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivityForResult(get, 0)
            } catch (_: ActivityNotFoundException) {
                tell(this, getString(R.string.no_picker))
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK) data?.data?.let(::add)
    }

    private fun add(uri: Uri) {
        copying?.stopped = true
        copying?.dialog?.dismiss()
        val (fullName, size) = describe(uri)
        val ending = fullName.substringAfterLast('.', "").lowercase().ifEmpty { MimeTypeMap.getSingleton().getExtensionFromMimeType(contentResolver.getType(uri)).orEmpty() }
        val name = (if (ending in TYPES || ending in OTHER_ENDINGS) fullName.substringBeforeLast('.') else fullName).replace(Regex("\\s+"), " ").trim()
            .ifEmpty { getString(R.string.unnamed) }
        lateinit var mine: Copying
        mine = Copying(AlertDialog.Builder(this).setMessage(getString(R.string.copying, name))
            .setNegativeButton(R.string.cancel) { dialog, _ -> dialog.cancel() }
            .setOnCancelListener { mine.stopped = true }
            .show())
        copying = mine
        val known = books.shelf.books.toList()
        thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) // a large copy would make the whole phone wait
            var percent = 0L
            val result = runCatching {
                books.copy(uri, name, ending, size, known, { mine.stopped }) { done ->
                    val now = if (size > 0) done * 100 / size else 0
                    if (now != percent) {
                        percent = now
                        runOnUiThread { mine.dialog.setMessage(getString(R.string.copying_percent, name, now)) }
                    }
                }
            }
            runOnUiThread { copied(mine, result) }
        }
    }

    private fun copied(mine: Copying, result: Result<Book?>) {
        val book = result.getOrNull()
        if (mine.stopped) {
            // Stopped just when it was ready.
            if (book != null && book !in books.shelf.books) books.file(book).delete()
            return
        }
        mine.dialog.dismiss()
        copying = null
        if (book != null) return open(book)
        tell(this, when (val e = result.exceptionOrNull()) {
            is Refused -> getString(when (e.why) {
                Refusal.OLD_WORD -> R.string.old_word
                Refusal.OLD_EXCEL -> R.string.old_excel
                Refusal.OLD_OFFICE -> R.string.old_office
                Refusal.PASSWORD -> R.string.password
                Refusal.UNKNOWN -> R.string.unknown_kind
            })
            is NoSpace -> getString(R.string.no_space, Formatter.formatShortFileSize(this, e.size))
            else -> getString(R.string.cannot_read)
        })
    }

    /** Name and size as the other app tells them; the size is -1 when it doesn't. */
    private fun describe(uri: Uri): Pair<String, Long> {
        val fallback = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
                if (it.moveToFirst()) (it.text(0) ?: fallback) to (it.text(1)?.toLongOrNull() ?: -1L) else null
            }
        } catch (_: Exception) { // another app's code
            null
        } ?: (fallback to -1L)
    }

    private fun Cursor.text(column: Int) = if (column < columnCount) getString(column) else null
}
