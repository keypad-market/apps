package io.github.djmcc34.ziptie

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.text.TextUtils
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import io.github.djmcc34.shared.ask
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell
import java.io.File
import java.text.DateFormat
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var browser: BrowserView
    private lateinit var unpacker: Unpacker
    private val thread = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var working: Working? = null

    /** The files that were unpacked for another app to open. */
    private val shown by lazy { File(cacheDir, "open") }

    val allowed get() = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        unpacker = Unpacker(applicationContext)
        browser = BrowserView(this, this, Environment.getExternalStorageDirectory())
        setContentView(browser)

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE

        browser.requestFocus()
        if (allowed) browser.go() else choose(this, null, listOf(getString(R.string.go_on) to ::ask), getString(R.string.why_allow))
    }

    override fun onDestroy() {
        super.onDestroy()
        working?.stop()
        working?.dialog?.dismiss()
        thread.shutdown()
    }

    // === SECTION: Permission ===

    fun ask() = requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 0)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        browser.invalidate()
        if (allowed) browser.go()
        // Android doesn't ask again after two refusals.
        else if (results.isNotEmpty() && !shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) tell(this, getString(R.string.allow_in_settings))
    }

    // === SECTION: Work in the background ===

    private inner class Working(title: Int) {
        @Volatile var stopped = false
        private val words = TextView(this@MainActivity).apply { maxLines = 3 }
        private val bar = ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            isIndeterminate = true
        }
        val dialog: AlertDialog = AlertDialog.Builder(this@MainActivity)
            .setTitle(title)
            .setView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (20 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad / 2, pad, 0)
                addView(words)
                addView(bar)
            })
            .setNegativeButton(R.string.cancel, null)
            .setCancelable(false)
            .create()

        /** Short work is done before anything is shown. */
        val show = Runnable {
            dialog.setOnKeyListener { _, key, event ->
                if (key == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) stop()
                false
            }
            dialog.show()
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).run {
                setOnClickListener { stop() } // stays until the work has really ended
                requestFocus()
            }
        }

        fun stop() {
            stopped = true
            unpacker.stop()
            words.setText(R.string.stopping)
        }

        fun show(at: Progress) {
            if (stopped) return
            val files = getString(R.string.file_of, at.files, at.ofFiles)
            val name = TextUtils.ellipsize(at.name, words.paint, words.width.toFloat(), TextUtils.TruncateAt.MIDDLE)
            words.text = "$name\n$files" + if (at.ofBytes > 0) getString(R.string.bytes_of, browser.size(at.bytes), browser.size(at.ofBytes))
                else if (at.bytes > 0) " · " + browser.size(at.bytes) else ""
            bar.isIndeterminate = at.ofBytes <= 0 && at.bytes > 0
            bar.progress = (if (at.ofBytes > 0) 1000 * at.bytes / at.ofBytes else 1000L * at.files / maxOf(1, at.ofFiles)).toInt()
        }
    }

    /** Runs [job] on another thread, one at a time, and [done] with its result. When it takes longer, a dialog tells how far it is. */
    fun <T> work(title: Int, job: (stopped: () -> Boolean, progress: (Progress) -> Unit) -> T, done: (T) -> Unit) {
        if (working != null) return
        val mine = Working(title)
        working = mine
        main.postDelayed(mine.show, 400)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        var last = 0L
        thread.execute {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) // else the whole phone waits
            val result = runCatching {
                job({ mine.stopped }) {
                    val now = SystemClock.uptimeMillis()
                    if (now - last > 200) {
                        last = now
                        main.post { mine.show(it) }
                    }
                }
            }
            main.post {
                if (isDestroyed) return@post
                main.removeCallbacks(mine.show)
                mine.dialog.dismiss()
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                working = null
                result.fold(done) { if (!mine.stopped) tell(this, message(it)) }
            }
        }
    }

    private fun message(e: Throwable) = getString(when ((e as? Trouble)?.why) {
        Why.PASSWORD -> R.string.password
        Why.SPLIT -> R.string.split
        Why.UNSUPPORTED -> R.string.unsupported
        Why.OLD_SOLID -> R.string.old_solid
        Why.TOO_LARGE -> R.string.too_large
        Why.TOO_MANY -> R.string.too_many
        Why.NO_SPACE -> R.string.no_space
        Why.DIED -> R.string.died
        Why.NOT_ARCHIVE -> R.string.not_archive
        Why.DAMAGED -> R.string.damaged
        Why.STOPPED -> R.string.stopped
        null -> R.string.failed
    })

    // === SECTION: Archives ===

    fun openArchive(file: File, extractAll: Boolean = false) = work(R.string.reading, { stopped, _ ->
        val archive = openArchive(file, unpacker::open)
        Opened(file, archive, list(archive, stopped))
    }) {
        if (extractAll) extract(it, it.contents.items) else browser.enter(it)
    }

    private fun room(folder: File) = (folder.usableSpace - RESERVE).coerceAtLeast(0)

    fun extract(from: Opened, items: List<Item>) {
        val files = items.filter { it.kind == Kind.FILE && !it.locked }
        if (files.isEmpty() && items.any { it.locked }) return tell(this, getString(R.string.password))
        work(R.string.reading, { _, _ -> existing(items, from.target) to room(from.file.parentFile!!) }) { (known, room) ->
            val total = files.sumOf { maxOf(0, it.size) }
            val sure = files.all { it.size >= 0 }
            val question = buildString {
                append(resources.getQuantityString(R.plurals.extract_question, files.size, files.size))
                append("\n").append(getString(R.string.to, from.target.relativeTo(Environment.getExternalStorageDirectory()).path))
                append("\n").append(if (sure) getString(R.string.needs, browser.size(total)) else getString(R.string.needs_unknown))
                append(getString(R.string.space, browser.size(room + RESERVE)))
                if (known.size == 1) append("\n").append(getString(R.string.one_there, known.first().name))
                else if (known.isNotEmpty()) append("\n").append(getString(R.string.some_there, known.size))
            }
            if (total > room) return@work tell(this, getString(R.string.no_space_numbers, browser.size(total), browser.size(room)))
            val ways = if (known.isEmpty()) listOf(getString(R.string.extract) to Existing.KEEP_BOTH)
                else listOf(getString(R.string.keep_both) to Existing.KEEP_BOTH, getString(R.string.skip) to Existing.SKIP, getString(R.string.replace) to Existing.REPLACE)
            choose(this, null, ways.map { (name, how) -> name to { extract(from, items, known, how) } } + (getString(R.string.cancel) to {}), question)
        }
    }

    private fun extract(from: Opened, items: List<Item>, known: Set<File>, how: Existing) = work(R.string.extracting, { stopped, progress ->
        extract(from.archive, items, from.target, known, how, room(from.file.parentFile!!), stopped, progress)
    }) { report ->
        tell(this, buildString {
            report.trouble?.let { append(message(it)).append("\n\n") }
            append(resources.getQuantityString(R.plurals.extracted, report.done, report.done, from.target.name))
            if (report.skipped > 0) append("\n").append(getString(R.string.skipped, report.skipped))
            if (report.failed.isNotEmpty()) {
                append("\n\n").append(getString(R.string.not_extracted)).append("\n")
                append(report.failed.take(5).joinToString("\n") { it.first })
                if (report.failed.size > 5) append("\n…")
                if (report.failed[0].second != report.trouble?.why) append("\n\n").append(message(Trouble(report.failed[0].second)))
            }
            append(leftOut(from.contents))
        })
        if (browser.opened == null) browser.go(select = from.target.name)
    }

    private fun leftOut(contents: Contents) = buildString {
        for ((n, words) in listOf(contents.links to R.plurals.links, contents.unsafe to R.plurals.unsafe, contents.locked to R.plurals.locked))
            if (n > 0) append("\n\n").append(resources.getQuantityString(words, n, n))
    }

    /** Unpacks one file to where only this app can see it, and gives another app leave to read it. */
    fun openItem(item: Item) {
        val from = browser.opened ?: return
        when {
            isApp(item.path!!) -> return tell(this, getString(R.string.no_apps))
            isArchiveName(item.path) -> return tell(this, getString(R.string.archive_inside))
            item.locked -> return tell(this, getString(R.string.password))
        }
        work(R.string.opening, { stopped, progress ->
            shown.deleteRecursively()
            val report = extract(from.archive, listOf(item), shown, emptySet(), Existing.KEEP_BOTH, room(cacheDir), stopped, progress)
            (report.trouble ?: report.failed.firstOrNull()?.let { Trouble(it.second) })?.let { throw it }
            place(shown, item.path)
        }) { openFile(it) }
    }

    fun openFile(file: File) {
        if (isApp(file.name)) return tell(this, getString(R.string.no_apps))
        if (!openElsewhere(this, file)) tell(this, getString(R.string.no_app_for, ending(file.name).ifEmpty { file.name }))
    }

    // === SECTION: Files of the phone ===

    private fun isName(name: String) = diskName(name) == name && '/' !in name && '\\' !in name && safePath(name) == name

    fun compress(folder: File, files: List<File>) {
        val first = if (files.size > 1) folder.name else if (files[0].isDirectory) files[0].name else files[0].name.substringBeforeLast('.')
        val name = free(File(folder, "$first.zip")).name
        ask(this, getString(R.string.compress_name), name, false, 200, name.length - 4) { typed ->
            val to = File(folder, if (typed.endsWith(".zip", true)) typed else "$typed.zip")
            if (!isName(to.name)) return@ask tell(this, getString(R.string.bad_name))
            if (to.exists()) return@ask tell(this, getString(R.string.name_taken, to.name))
            work(R.string.compressing, { stopped, progress -> compress(files, to, room(folder), stopped, progress) }) { browser.go(select = to.name) }
        }
    }

    /** The ending isn't selected, so that it isn't lost by accident. */
    private fun beforeEnding(file: File) = if (file.isDirectory || ending(file.name).isEmpty()) file.name.length else file.name.length - ending(file.name).length - 1

    fun rename(file: File) = ask(this, getString(R.string.rename_title), file.name, false, 240, beforeEnding(file)) { typed ->
        val to = File(file.parentFile, typed)
        when {
            typed == file.name -> Unit
            !isName(typed) -> tell(this, getString(R.string.bad_name))
            // Only in capitals different is still the same file.
            to.exists() && !typed.equals(file.name, true) -> tell(this, getString(R.string.name_taken, typed))
            !file.renameTo(to) -> tell(this, getString(R.string.failed))
            else -> browser.go(select = typed)
        }
    }

    private fun sum(files: List<File>, stopped: () -> Boolean) = tree(files, stopped).filter { it.isFile }.let { all -> all.size to all.sumOf { it.length() } }

    fun delete(files: List<File>) = work(R.string.reading, { stopped, _ -> sum(files, stopped) }) { (n, bytes) ->
        val what = files.singleOrNull()?.name ?: getString(R.string.selected, files.size)
        val question = if (files.size == 1 && files[0].isFile) getString(R.string.delete_one, what, browser.size(bytes))
            else resources.getQuantityString(R.plurals.delete_many, n, what, n, browser.size(bytes))
        confirm(this, question) {
            work(R.string.deleting, { stopped, progress ->
                try {
                    delete(files, stopped, progress)
                } catch (e: Trouble) {
                    if (e.why == Why.STOPPED) 0 else throw e
                }
            }) { failed ->
                browser.go()
                if (failed > 0) tell(this, resources.getQuantityString(R.plurals.not_deleted, failed, failed))
            }
        }
    }

    // === SECTION: Texts ===

    fun properties(lines: List<BrowserView.Line>, archive: Opened?) = work(R.string.reading, { stopped, _ ->
        if (archive != null) itemsOf(archive.contents.items, lines.map { it.node!! }).filter { it.kind == Kind.FILE }.let { all -> all.size to all.sumOf { maxOf(0, it.size) } }
        else sum(lines.map { it.file!! }, stopped)
    }) { (n, bytes) ->
        val file = lines.singleOrNull()?.file
        tell(this, buildString {
            append(resources.getQuantityString(R.plurals.files, n, n)).append(" · ").append(browser.size(bytes))
            if (file != null) append("\n").append(getString(R.string.changed, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(file.lastModified())))
            if (archive == null) return@buildString
            val all = archive.contents.items
            append("\n\n").append(getString(R.string.whole_archive, archive.file.name)).append("\n")
            all.count { it.kind == Kind.FILE }.let { append(resources.getQuantityString(R.plurals.files, it, it)) }
            append(" · ").append(getString(R.string.packed, browser.size(all.sumOf { maxOf(0, it.size) }), browser.size(archive.file.length())))
            append(leftOut(archive.contents))
        }, lines.singleOrNull()?.name ?: getString(R.string.selected, lines.size))
    }

    fun help() = tell(this, getString(R.string.help_text), getString(R.string.help))

    fun licenses() = tell(this, assets.open("licenses.txt").bufferedReader().use { it.readText() }, getString(R.string.licenses))
}
