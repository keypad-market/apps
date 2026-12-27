package io.github.djmcc34.thumbindex

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import io.github.djmcc34.shared.Result
import io.github.djmcc34.shared.SearchTexts
import io.github.djmcc34.shared.SearchView
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.time.LocalDate
import java.util.concurrent.Executors

class MainActivity : Activity(), SearchView.Keys, ArticleView.Keys {
    /** Read in place, from the app's own file. */
    private val dictionary by lazy {
        assets.openFd("dictionary.bin").use { file ->
            FileInputStream(file.fileDescriptor).channel.use { Dictionary(it.map(FileChannel.MapMode.READ_ONLY, file.startOffset, file.length)) }
        }
    }
    lateinit var shelf: Shelf
        private set
    private val savedFile by lazy { AtomicFile(File(filesDir, "words.txt")) }

    private lateinit var screen: FrameLayout
    private lateinit var search: SearchView
    private lateinit var article: ArticleView
    private var list: WordsView? = null
    private val pages = ArrayDeque<Page>() // the one on the screen is the last

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var wanted = 0 // counts up, so that older searches know they aren't wanted anymore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shelf = try { Shelf.decode(savedFile.openRead().bufferedReader().use { it.readText() }) } catch (_: IOException) { Shelf() }
        search = SearchView(this, SearchTexts(getString(R.string.type_word), getString(R.string.menu), getString(R.string.ok_open), getString(R.string.down_list)), false, this)
        article = ArticleView(this, this)
        screen = FrameLayout(this)
        setContentView(screen)

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE

        savedInstanceState?.getString("text")?.let {
            search.field.setText(it)
            search.field.setSelection(it.length)
        }
        savedInstanceState?.getStringArray("pages")?.forEach { saved ->
            val p = saved.split(" ", limit = 4)
            pages += Page(p[0].toInt(), p[3].ifEmpty { null }, p[1].toInt(), p[2].toInt())
        }
        if (pages.isEmpty()) search() else showPage()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("text", search.field.text.toString())
        outState.putStringArray("pages", pages.map { "${it.number} ${it.cursor} ${it.scroll} ${it.via ?: ""}" }.toTypedArray())
    }

    /** The app can stay open overnight, and then there is a new word of the day. */
    override fun onStart() {
        super.onStart()
        if (search.field.text.isBlank() && !search.rows.isFocused) typed("")
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    private fun show(view: View) {
        if (screen.getChildAt(0) !== view) {
            screen.removeAllViews()
            screen.addView(view)
        }
        if (view !== search) getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(screen.windowToken, 0)
    }

    // === SECTION: Searching ===

    override fun typed(text: String) {
        val mine = ++wanted
        if (text.isBlank()) {
            val today = dictionary.daily(LocalDate.now().toEpochDay())
            search.rows.show(getString(R.string.home_heading), listOf(Result(today.word, getString(R.string.of_the_day), today.number)) +
                shelf.history.filter { it != today.word }.take(20).mapNotNull { word -> dictionary.find(word).firstOrNull()?.let { Result(it.word, number = it.number) } })
            return
        }
        worker.execute {
            if (wanted != mine) return@execute
            val hits = dictionary.suggest(text)
            main.post {
                if (wanted != mine || isDestroyed) return@post
                val guessed = hits.isNotEmpty() && hits.all { it.match == Match.SPELLING }
                search.rows.show(getString(if (hits.isEmpty()) R.string.not_found else R.string.did_you_mean).takeIf { hits.isEmpty() || guessed } ?: "",
                    hits.map { hit ->
                        Result(hit.entry.word, when (hit.match) {
                            Match.STARTS -> ""
                            Match.BASE_FORM -> getString(R.string.base_form)
                            Match.SPELLING -> if (guessed) "" else getString(R.string.spelling)
                        }, hit.entry.number)
                    })
            }
        }
    }

    /** Back in the results it was left from, or a new search. */
    private fun backToSearch() {
        show(search)
        if (search.rows.results.isNotEmpty() && cameFromRows) {
            search.rows.enter()
        } else search.type()
    }

    private var cameFromRows = false

    override fun search() {
        pages.clear()
        list = null
        fromList = null
        show(search)
        if (search.field.text.isEmpty()) typed("") else search.field.setText("")
        search.type()
    }

    override fun open(result: Result) {
        cameFromRows = search.rows.isFocused
        open(dictionary.entry(result.number))
    }

    override fun leave() = finish()

    // === SECTION: Articles ===

    /** A word that is only a form of another one, such as ran, leads to that one. */
    private fun open(entry: Entry, via: String? = null) {
        val article = dictionary.article(entry.number)
        val base = article.bases.singleOrNull()?.takeIf { article.parts.isEmpty() }?.let { dictionary.find(it).firstOrNull() }
        if (base != null && via == null) return open(base, entry.word)
        shelf.add(entry.word)
        save()
        pages += Page(entry.number, via)
        showPage()
    }

    private fun showPage() {
        val page = pages.last()
        val entry = dictionary.entry(page.number)
        list = null
        show(article)
        article.show(entry, dictionary.article(page.number), dictionary.find(entry.word) - entry, page)
        article.isFavorite = entry.word in shelf.favorites
        article.requestFocus()
    }

    /** A word from an article or a list. */
    override fun lookUp(text: String) {
        val found = dictionary.lookUp(text).firstOrNull()
            ?: text.split('-', '’', '\'').takeIf { it.size > 1 }?.firstNotNullOfOrNull { dictionary.lookUp(it).firstOrNull() }
            ?: return tell(this, getString(R.string.no_article, text))
        if (pages.lastOrNull()?.number == found.number && list == null) return tell(this, getString(R.string.same_word, found.word))
        open(found, text.takeIf { fold(it) != fold(found.word) })
    }

    override fun back() {
        pages.removeLast()
        fromList?.takeIf { pages.isEmpty() }?.let { return open(it) }
        if (pages.isEmpty()) backToSearch() else showPage()
    }

    // === SECTION: Lists ===

    private var fromList: WordsView? = null // the list that the first page was opened from

    private fun open(view: WordsView) {
        fromList = view
        list = view
        show(view)
        view.requestFocus()
    }

    private fun openList(favorites: Boolean) {
        pagesBefore = pages.toList()
        pages.clear()
        open(WordsView(this, favorites))
    }

    private var pagesBefore = emptyList<Page>() // what was open before the list

    fun closeList() {
        list = null
        fromList = null
        pages.clear()
        pages.addAll(pagesBefore)
        if (pages.isEmpty()) backToSearch() else showPage()
    }

    override fun favorite() {
        val word = dictionary.entry(pages.last().number).word
        shelf.toggle(word)
        save()
        article.isFavorite = word in shelf.favorites
    }

    fun askRemove(word: String, favorite: Boolean) = confirm(this, getString(R.string.remove_question, word)) {
        if (favorite) shelf.favorites -= word else shelf.history -= word
        save()
        list?.invalidate()
    }

    fun askClear() = confirm(this, getString(R.string.clear_question)) {
        shelf.history = emptyList()
        save()
        list?.invalidate()
    }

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

    // === SECTION: Menu ===

    override fun menu() = choose(this, null, buildList {
        fun add(name: Int, action: () -> Unit) = add(getString(name) to action)
        val reading = screen.getChildAt(0) === article
        if (reading) {
            add(R.string.search, ::search)
            add(if (article.isFavorite) R.string.unfavorite else R.string.favorite, ::favorite)
        }
        add(R.string.word_of_the_day) { open(dictionary.daily(LocalDate.now().toEpochDay())) }
        add(R.string.history) { openList(false) }
        add(R.string.favorites) { openList(true) }
        add(R.string.licenses) { tell(this@MainActivity, assets.open("licenses.txt").bufferedReader().use { it.readText() }, getString(R.string.licenses)) }
        add(R.string.help, ::help)
    })

    fun help() = tell(this, getString(R.string.help_text), getString(R.string.help))
}
