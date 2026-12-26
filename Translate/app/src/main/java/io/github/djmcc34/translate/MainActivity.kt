package io.github.djmcc34.translate

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.Formatter
import android.util.AtomicFile
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import io.github.djmcc34.shared.RowsView
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

private const val STORAGE = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/"
private const val RESERVE = 200_000_000L // stays free for the rest of the phone

class MainActivity : Activity(), PageView.Keys {
    val languages by lazy { parseLanguages(assets.open("languages.txt").bufferedReader().use { it.readText() }) }
    val folder by lazy { File(filesDir, "languages").apply { mkdirs() } }
    lateinit var shelf: Shelf
        private set
    var language: Language? = null
        private set
    private var toIt = true

    private lateinit var screen: FrameLayout
    private lateinit var page: PageView
    private var list: RowsView? = null
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("state", MODE_PRIVATE) }
    private val savedFile by lazy { AtomicFile(File(filesDir, "saved.txt")) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shelf = try { Shelf.decode(savedFile.openRead().bufferedReader().use { it.readText() }) } catch (_: IOException) { Shelf() }
        page = PageView(this, this)
        screen = FrameLayout(this).apply { addView(page) }
        setContentView(screen)

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE

        toIt = prefs.getBoolean("toIt", true)
        page.field.setText(prefs.getString("text", ""))
        page.field.setSelection(page.field.text.length)
        val here = installed(languages, folder)
        language = here.find { it.code == prefs.getString("language", null) } ?: here.firstOrNull()
        if (language == null) open(LanguagesView(this)) else write()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        prepare()
    }

    override fun onPause() {
        super.onPause()
        keep()
    }

    override fun onStop() {
        super.onStop()
        visible = false
        worker.execute(::release)
    }

    override fun onDestroy() {
        super.onDestroy()
        wanted++
        getting?.stop()
        getting?.dialog?.dismiss()
        worker.shutdown()
        loader.shutdown()
    }

    private fun keep() = prefs.edit().putString("text", page.field.text.toString()).putBoolean("toIt", toIt).putString("language", language?.code).apply()

    // === SECTION: Translating ===

    // Only the worker touches these two. One model is loaded at a time, and none while the app is hidden.
    private var engine: Engine? = null
    private var loaded: Pair<Language, Boolean>? = null

    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var visible = false
    @Volatile private var wanted = 0 // counts up, so that older work knows it isn't wanted anymore
    @Volatile private var current: Pair<Language, Boolean>? = null
    private var shown: Saved? = null

    private fun release() {
        engine?.close()
        engine = null
        loaded = null
    }

    private fun load(key: Pair<Language, Boolean>): Engine {
        engine?.let { if (loaded == key) return it }
        release()
        return Engine(File(folder, key.first.code), if (key.second) TO else FROM).also {
            engine = it
            loaded = key
        }
    }

    /** Loads the model while the text is still being written. */
    private fun prepare() {
        val key = language?.let { it to toIt }
        current = key
        if (key != null && visible) worker.execute {
            // Trouble is told when a text is translated.
            if (visible && current == key) try { load(key) } catch (_: IOException) { }
        }
    }

    override fun translate() {
        val text = page.field.text.toString().trim()
        val key = (language ?: return open(LanguagesView(this))) to toIt
        if (text.isEmpty()) return
        keep()
        val mine = ++wanted
        shown = null
        page.showResult(text, null, key.first, key.second)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        worker.execute {
            val (from, to) = (Locale.ENGLISH to key.first.locale).let { (a, b) -> if (key.second) a to b else b to a }
            val done = runCatching {
                val engine = load(key)
                translateText(text, from, to) { sentence ->
                    if (wanted != mine) throw Stopped()
                    engine.translate(sentence)
                }
            }
            if (!visible) release()
            main.post {
                if (isDestroyed || wanted != mine) return@post
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                done.fold({ result ->
                    val saved = Saved(key.first.code, key.second, text, result)
                    shelf.add(saved)
                    save()
                    show(saved)
                }) {
                    write()
                    tell(this, getString(R.string.cannot_translate, key.first.name))
                }
            }
        }
    }

    // === SECTION: Pages ===

    private fun showTitle() {
        val name = language?.name ?: return
        val english = getString(R.string.english)
        page.showTitle(if (toIt) english else name, if (toIt) name else english)
    }

    private fun write() {
        wanted++
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        shown = null
        showTitle()
        page.write()
    }

    private fun open(view: RowsView) {
        if (list == null && page.writing) keep()
        list?.let(screen::removeView)
        list = view
        page.visibility = View.GONE
        screen.addView(view)
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(screen.windowToken, 0)
        view.requestFocus()
    }

    fun closeList() {
        if (language == null) return finish()
        list?.let(screen::removeView)
        list = null
        page.visibility = View.VISIBLE
        shown?.let(::show) ?: write()
    }

    /** A result, new or from the history. */
    fun show(s: Saved) {
        val its = languages.find { it.code == s.code } ?: return
        if (list != null) {
            list?.let(screen::removeView)
            list = null
            page.visibility = View.VISIBLE
        }
        if (File(folder, its.code).isDirectory && (its != language || s.toIt != toIt)) {
            language = its
            toIt = s.toIt
            prepare()
        }
        shown = s
        val english = getString(R.string.english)
        page.showTitle(if (s.toIt) english else its.name, if (s.toIt) its.name else english)
        page.showResult(s.source, s.result, its, s.toIt)
        page.showFavorite(shelf.isFavorite(s))
    }

    /** From a result, the other one can answer: the page is empty then. The text before is in the history. */
    override fun swap() {
        if (language == null) return
        if (!page.writing) page.field.setText("")
        toIt = !toIt
        prepare()
        keep()
        write()
    }

    override fun edit() {
        val s = shown ?: return
        page.field.setText(s.source)
        page.field.setSelection(page.field.text.length)
        write()
    }

    override fun back() = if (page.writing) finish() else write()

    override fun menu() = choose(this, null, buildList {
        fun add(name: Int, action: () -> Unit) = add(getString(name) to action)
        add(R.string.languages) { open(LanguagesView(this@MainActivity)) }
        add(R.string.history) { open(SavedView(this@MainActivity, false)) }
        add(R.string.favorites) { open(SavedView(this@MainActivity, true)) }
        shown?.let { s ->
            add(if (shelf.isFavorite(s)) R.string.unfavorite else R.string.favorite, ::favorite)
            add(R.string.copy) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, s.result)) }
        }
        if (page.writing && page.field.text.isNotEmpty()) add(R.string.clear) { page.field.setText("") }
        add(R.string.licenses, ::licenses)
        add(R.string.help, ::help)
    })

    fun help() = tell(this, getString(R.string.help_text), getString(R.string.help))

    private fun licenses() = tell(this, assets.open("licenses.txt").bufferedReader().use { it.readText() }, getString(R.string.licenses))

    // === SECTION: History and favorites ===

    private fun save() {
        val out = try { savedFile.startWrite() } catch (_: IOException) { return tell(this, getString(R.string.not_saved)) }
        try {
            out.write(shelf.encode().toByteArray())
            savedFile.finishWrite(out)
        } catch (_: IOException) {
            savedFile.failWrite(out)
            tell(this, getString(R.string.not_saved))
        }
    }

    override fun favorite() { shown?.let(::toggle) }

    fun toggle(s: Saved) {
        shelf.toggle(s)
        save()
        if (shown != null) page.showFavorite(shelf.isFavorite(shown!!))
    }

    fun askRemove(s: Saved) = confirm(this, getString(R.string.remove_question, s.source.take(60))) {
        shelf.remove(s)
        save()
        list?.invalidate()
    }

    fun askClear() = confirm(this, getString(R.string.clear_question)) {
        shelf.clearHistory()
        save()
        list?.invalidate()
    }

    // === SECTION: Languages ===

    fun use(l: Language) {
        if (l != language) {
            language = l
            prepare()
            keep()
        }
        shown = null
        closeList()
    }

    fun askDelete(l: Language) = confirm(this, getString(R.string.delete_question, l.name, Formatter.formatShortFileSize(this, onDisk(l, folder)))) {
        // On the worker, so that the files aren't in use.
        current = null
        worker.execute {
            if (loaded?.first == l) release()
            delete(l, folder)
            main.post {
                if (isDestroyed) return@post
                if (language == l) language = installed(languages, folder).firstOrNull()
                if (shown?.code == l.code) shown = null
                prepare()
                keep()
                (list as? LanguagesView)?.load()
            }
        }
    }

    private inner class Getting(val language: Language) {
        @Volatile var stopped = false
        @Volatile var connection: HttpURLConnection? = null
        private val total = language.download
        private val words = TextView(this@MainActivity)
        private val bar = ProgressBar(this@MainActivity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        val dialog: AlertDialog = AlertDialog.Builder(this@MainActivity)
            .setTitle(getString(R.string.getting, language.name))
            .setView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (20 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad / 2, pad, 0)
                addView(words)
                addView(bar)
            })
            .setNegativeButton(R.string.cancel, null)
            .setCancelable(false)
            .setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) stop()
                false
            }
            .show()

        init {
            show(0)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).run {
                setOnClickListener { stop() } // stays until the work has really ended
                requestFocus()
            }
        }

        fun show(bytes: Long) {
            if (stopped) return
            words.text = getString(R.string.bytes_of, bytes / 1_000_000, (total + 999_999) / 1_000_000)
            bar.progress = (1000 * bytes / total).toInt()
        }

        fun stop() {
            stopped = true
            words.setText(R.string.stopping)
            val open = connection
            Thread { open?.disconnect() }.start() // a dead connection would wait half a minute
        }

        fun connect(path: String): InputStream {
            if (stopped) throw Stopped()
            val c = URL(STORAGE + path).openConnection() as HttpURLConnection
            connection = c
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Accept-Encoding", "identity") // else Android could unpack it itself
            if (c.responseCode != 200) throw Missing()
            return c.inputStream
        }
    }

    private class Missing : IOException()

    private val loader = Executors.newSingleThreadExecutor()
    private var getting: Getting? = null

    fun get(l: Language) {
        if (getting != null) return
        val space = folder.usableSpace - RESERVE
        val needs = missing(l, folder)
        if (needs > space) return tell(this, getString(R.string.no_space, Formatter.formatShortFileSize(this, needs), Formatter.formatShortFileSize(this, space.coerceAtLeast(0))))
        val mine = Getting(l)
        getting = mine
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        loader.execute {
            var last = 0L
            val done = runCatching {
                download(l, folder, mine::connect, { mine.stopped }) {
                    val now = SystemClock.uptimeMillis()
                    if (now - last > 200) {
                        last = now
                        main.post { mine.show(it) }
                    }
                }
            }
            main.post {
                if (isDestroyed) return@post
                getting = null
                mine.dialog.dismiss()
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                done.fold({ use(l) }) {
                    (list as? LanguagesView)?.load()
                    if (!mine.stopped) tell(this, getString(when (it) {
                        is Damaged -> R.string.damaged
                        is Missing -> R.string.missing
                        else -> R.string.no_connection
                    }))
                }
            }
        }
    }
}
