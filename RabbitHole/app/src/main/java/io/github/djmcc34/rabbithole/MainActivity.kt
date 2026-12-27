package io.github.djmcc34.rabbithole

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.util.AtomicFile
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import io.github.djmcc34.shared.Result
import io.github.djmcc34.shared.Row
import io.github.djmcc34.shared.SearchTexts
import io.github.djmcc34.shared.SearchView
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.Semaphore
import javax.net.ssl.SSLException

private val SIZES = floatArrayOf(14f, 16f, 19f, 23f)
private const val DAY = 24 * 60 * 60 * 1000L
private const val TYPING = 350L // ms without a key before asking for suggestions
private const val MOST_SCREENS = 100

class MainActivity : Activity(), SearchView.Keys, ReaderView.Host {
    private val net by lazy { Net("RabbitHole/${packageManager.getPackageInfo(packageName, 0).versionName} (https://github.com/keypad-market/apps)") }
    private val store by lazy { Store(File(filesDir, "saved"), File(cacheDir, "articles")) }
    private val shelfFile by lazy { AtomicFile(File(filesDir, "lists.txt")) }
    private val settings by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val languages by lazy { readLanguages(assets.open("languages.txt").bufferedReader().use { it.readText() }) }
    private lateinit var shelf: Shelf

    private lateinit var screen: FrameLayout
    private lateinit var searchView: SearchView
    private lateinit var reader: ReaderView

    /** What Back returns to, above the search: a [Page], or the view of a list or a picture. The last one is on the screen. */
    private val stack = ArrayList<Any>()

    private val workers = Executors.newFixedThreadPool(5)
    private val threeAtOnce = Semaphore(3) // as Wikimedia asks
    private val main = Handler(Looper.getMainLooper())
    private var searching = Asking()
    private val saving = HashSet<Key>()

    private val lang get() = settings.getString("language", "en")!!
    private val size get() = SIZES[settings.getInt("size", 1).coerceIn(SIZES.indices)]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shelf = try { Shelf.decode(shelfFile.openRead().bufferedReader().use { it.readText() }) } catch (_: IOException) { Shelf() }
        searchView = newSearchView()
        reader = ReaderView(this, this)
        screen = FrameLayout(this)
        setContentView(screen)

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE

        savedInstanceState?.getStringArray("pages")?.forEach { line ->
            val p = line.split('\t')
            stack += Page(Key(p[0], p[1]), p[2] == "true", null, p[3].toInt(), p[4].toInt(), p[5].toInt())
        }
        if (stack.isEmpty()) search() else showTop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArray("pages", stack.filterIsInstance<Page>().filter { it.key.title.isNotEmpty() }.takeLast(20)
            .map { listOf(it.key.lang, it.key.title, it.fromSaved, it.part, it.item, it.dy).joinToString("\t") }.toTypedArray())
    }

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacksAndMessages(null)
        searching.stop()
        stack.forEach { (it as? Page)?.asking?.stop() }
        workers.shutdown()
    }

    // === SECTION: Screens ===

    private fun show(view: View) {
        if (screen.getChildAt(0) !== view) {
            screen.removeAllViews()
            screen.addView(view)
        }
        if (view === searchView) return
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(screen.windowToken, 0)
        view.requestFocus()
    }

    private fun push(what: Any) {
        leaveTop()
        stack += what
        if (stack.size > MOST_SCREENS) stack.removeAt(0)
        stack.filterIsInstance<Page>().dropLast(8).forEach { it.article = null } // still in the cache
        showTop()
    }

    /** Nobody waits for the page on the screen anymore. */
    private fun leaveTop() {
        (stack.lastOrNull() as? Page)?.let {
            it.asking.stop()
            it.asking = Asking()
        }
    }

    private fun showTop() {
        when (val top = stack.lastOrNull()) {
            null -> {
                show(searchView)
                if (searchView.rows.results.isNotEmpty() && fromRows) searchView.rows.enter() else searchView.type()
            }
            is Page -> {
                show(reader)
                showMark()
                reader.show(top)
                if (top.article == null) load(top)
            }
            is View -> show(top)
        }
    }

    override fun back() {
        leaveTop()
        stack.removeAt(stack.lastIndex)
        showTop()
    }

    override fun leave() = finish()

    // === SECTION: Searching ===

    private var fromRows = false

    private fun newSearchView() = SearchView(this, SearchTexts(getString(R.string.type_here, languages.firstOrNull { it.code == lang }?.english ?: lang),
        getString(R.string.menu), getString(R.string.ok_open), getString(R.string.down_list)), true, this)

    fun search() {
        leaveTop()
        stack.clear()
        fromRows = false
        if (searchView.field.text.isEmpty()) typed("") else searchView.field.setText("")
        showTop()
    }

    /** The numbers of results that are no articles. */
    private val random = -1
    private val everywhere = -2
    private val retry = -3
    private val saved = -4

    override fun typed(text: String) {
        searching.stop()
        searching = Asking()
        main.removeCallbacks(suggest)
        if (text.isBlank()) searchView.rows.show("", listOf(Result(getString(R.string.random), getString(R.string.random_note), random)) +
            shelf.history.take(20).mapIndexed { i, key -> Result(key.title, if (key.lang == lang) getString(R.string.read_before) else languageName(key.lang), i) })
        else main.postDelayed(suggest, TYPING)
    }

    private val suggest = Runnable {
        val text = searchView.field.text.toString().trim()
        ask(titlesUrl(lang, text)) { found ->
            searchView.rows.show(getString(R.string.no_title).takeIf { found.isEmpty() } ?: "",
                found.map { Result(it.title, it.about) } + Result(getString(R.string.everywhere), getString(R.string.everywhere_note, text), everywhere))
        }
    }

    private fun ask(url: String, show: (List<Found>) -> Unit) {
        val asking = searching
        searchView.rows.show(getString(R.string.searching), emptyList())
        work({ readFound(get(url, asking)) }, { if (asking === searching) show(it) }) {
            if (asking === searching) searchView.rows.show(short(it), listOf(Result(getString(R.string.try_again), number = retry), Result(getString(R.string.saved), number = saved)))
        }
    }

    override fun open(result: Result) {
        fromRows = searchView.rows.isFocused
        when (result.number) {
            random -> push(Page(Key(lang, "")))
            retry -> typed(searchView.field.text.toString())
            saved -> showSaved()
            everywhere -> {
                val text = searchView.field.text.toString().trim()
                searching = Asking()
                ask(textsUrl(lang, text)) { found ->
                    searchView.rows.show(getString(if (found.isEmpty()) R.string.nothing_found else R.string.found_in_text), found.map { Result(it.title, it.about) })
                    if (found.isNotEmpty()) searchView.rows.enter()
                }
            }
            else -> push(Page(if (searchView.field.text.isBlank()) shelf.history[result.number] else Key(lang, result.name)))
        }
    }

    // === SECTION: Loading ===

    private fun get(url: String, asking: Asking): String {
        threeAtOnce.acquire()
        try { return net.text(url, asking) } finally { threeAtOnce.release() }
    }

    /** [action] on a worker, then [done] or [failed] with a text for people on the main thread, if the app is still open. */
    private fun <T> work(action: () -> T, done: (T) -> Unit, failed: (String) -> Unit): Future<*> = workers.submit {
        val answer = try { kotlin.Result.success(action()) } catch (e: ExecutionException) { kotlin.Result.failure(e.cause ?: e) } catch (e: Exception) { kotlin.Result.failure(e) } catch (e: OutOfMemoryError) { kotlin.Result.failure(e) }
        main.post {
            if (isDestroyed) return@post
            answer.fold(done) { if (it !is Stopped) failed(reason(it)) }
        }
    }

    private fun reason(e: Throwable) = when (e) {
        is Missing -> getString(R.string.missing)
        is Busy -> getString(R.string.busy, e.seconds)
        is SocketTimeoutException -> getString(R.string.slow)
        is SSLException -> getString(R.string.unsafe)
        is BadAnswer -> getString(R.string.bad_answer, e.message)
        is OutOfMemoryError -> getString(R.string.too_big)
        else -> getString(R.string.offline)
    }

    /** The first sentence, for places with one line. */
    private fun short(reason: String) = reason.substringBefore(". ").trimEnd('.') + "."

    private fun load(page: Page) {
        val asking = page.asking
        page.message = null
        work({
            if (page.key.title.isEmpty()) page.key = Key(page.key.lang, readRandom(get(randomUrl(page.key.lang), asking)))
            val key = page.key
            val now = System.currentTimeMillis()
            val cached = store.cachedHead(key)
            if (page.fromSaved) store.saved(key) ?: throw Missing()
            else if (cached != null && now - cached.time in 0..DAY) cached
            else try {
                val lead = workers.submit<String> { get(leadUrl(key.lang, key.title), asking) }
                val head = readHead(key.lang, get(headUrl(key.lang, key.title), asking), now)
                val real = Key(key.lang, head.title) // without the redirect
                keep { store.keepHead(real, head) }
                val blocks = readPart(lead.get())
                keep { store.keepPart(real, head, 0, blocks) }
                head.with(0, blocks)
            } catch (e: Exception) {
                val real = (e as? ExecutionException)?.cause ?: e
                if (real is Stopped || real is Missing) throw real
                cached ?: store.saved(key) ?: throw real // an older one is better than none
            }
        }, { article ->
            if (page.asking === asking) {
                page.key = Key(article.lang, article.title)
                page.article = withSource(article, page.fromSaved)
                shelf.read(page.key)
                keepShelf()
                if (reader.isShowing(page)) {
                    showMark()
                    reader.show(page)
                }
            }
        }) { if (page.asking === asking) { page.message = it; reader.invalidate() } }
    }

    /** The cache is only a help: a full phone must not keep anybody from reading. */
    private fun keep(action: () -> Unit) { try { action() } catch (_: IOException) { } }

    override fun again() { (stack.lastOrNull() as? Page)?.let { load(it); reader.invalidate() } }

    override fun want(page: Page, part: Int) {
        val article = page.article ?: return
        val asking = page.asking
        val textSize = size
        work({
            val blocks = article.parts[part].blocks ?: store.cachedPart(page.key, article, part) ?: readPart(get(partUrl(article, part), asking)).also { keep { store.keepPart(page.key, article, part, it) } }
            val shown = when {
                part == 0 && article.title.length > 18 -> listOf(Block('H', 1, article.title)) + blocks
                blocks.isEmpty() || blocks.size == 1 && blocks[0].kind == 'H' -> listOf(Block('H', 2, article.parts[part].title), Block('N', 0, getString(R.string.only_notes)))
                else -> blocks
            }
            blocks to lay(shown, reader.textWidth, reader.px(textSize).toFloat(), languages.firstOrNull { it.code == article.lang }?.rightToLeft == true && article.parts[part].section != "", getString(R.string.picture), reader::px)
        }, { (blocks, laid) ->
            if (page.asking === asking && textSize == size) {
                page.article = page.article?.with(part, blocks)
                if (reader.isShowing(page)) reader.arrived(part, laid)
            }
        }) { if (page.asking === asking && reader.isShowing(page)) reader.failed(part, short(it)) }
    }

    /** The source and the license, below every article. */
    private fun withSource(article: Article, saved: Boolean): Article {
        val address = webAddress(article.lang, article.title)
        val name = getString(R.string.source_name)
        val history = getString(R.string.source_history)
        val license = getString(R.string.source_license)
        val text = getString(R.string.source, name, address, history, license, DateFormat.getMediumDateFormat(this).format(article.time)) + if (saved) " " + getString(R.string.source_saved) else ""
        fun link(s: String, target: String) = text.indexOf(s).let { Span(it, it + s.length, 'L', "e:$target") }
        val blocks = listOf(Block('H', 2, getString(R.string.source_title)), Block('P', 0, text, listOf(link(address, address),
            link(history, "${site(article.lang)}/w/index.php?title=${address.substringAfter("/wiki/")}&action=history"), link(license, "https://creativecommons.org/licenses/by-sa/4.0/"))))
        return Article(article.lang, article.title, article.revision, article.time, article.contents, article.parts + Part("", getString(R.string.source_title), blocks))
    }

    // === SECTION: Reading ===

    override fun open(target: String) {
        val page = stack.lastOrNull() as? Page ?: return
        val rest = target.drop(2)
        when (target.take(2)) {
            "w:" -> follow(page.key.lang, rest)
            "x:" -> follow(rest.substringBefore(':'), rest.substringAfter(':'))
            "p:" -> openPicture(rest)
            "e:" -> confirm(this, getString(R.string.web_question, rest)) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rest))) } catch (_: ActivityNotFoundException) { tell(this, getString(R.string.no_browser)) }
            }
            else -> page.article?.contents?.firstOrNull { it.anchor == target.drop(1) }?.let(::jump) ?: tell(this, getString(R.string.no_place))
        }
    }

    private fun follow(lang: String, link: String) {
        val page = stack.last() as Page
        val title = link.substringBefore('#')
        val goal = link.substringAfter('#', "").ifEmpty { null }
        if (title == page.key.title && lang == page.key.lang) goal?.let { open("#" + it) } else push(Page(Key(lang, title), goal = goal))
    }

    /** Comes back to the old place with Back, like any link. */
    private fun jump(entry: Entry) {
        val page = stack.last() as Page
        val there = Page(page.key, page.fromSaved)
        there.article = page.article
        push(there)
        reader.jump(entry)
    }

    override fun contents() {
        val page = stack.lastOrNull() as? Page ?: return
        val article = page.article ?: return
        val entries = article.contents
        push(ListScreen(this, getString(R.string.contents), getString(R.string.no_contents), maxOf(0, entries.indexOfFirst { it.part == page.part }),
            { entries.map(::contentsRow) }) { i ->
            back()
            jump(entries[i])
        })
    }

    /** Long titles go on in the second line. */
    private fun contentsRow(entry: Entry): Row {
        val space = "   ".repeat(entry.level - 1)
        val cut = if (entry.title.length <= 21) -1 else entry.title.lastIndexOf(' ', 21)
        return if (cut <= 0) Row(space + entry.title) else Row(space + entry.title.take(cut), space + entry.title.drop(cut + 1))
    }

    override fun textSize() {
        settings.edit().putInt("size", (settings.getInt("size", 1) + 1) % SIZES.size).apply()
        (stack.lastOrNull() as? Page)?.let(reader::show)
    }

    private fun openPicture(url: String) {
        val asking = Asking()
        lateinit var view: PictureView
        fun load() {
            view.failed = false
            view.message = getString(R.string.loading)
            work({ threeAtOnce.acquire(); try { decodePicture(net.get(url, asking)) ?: throw BadAnswer("no picture") } finally { threeAtOnce.release() } }, { view.picture = it }) {
                view.failed = true
                view.message = short(it) + "\n" + getString(R.string.ok_again)
            }
        }
        view = PictureView(this, ::load) { asking.stop(); back() }
        push(view)
        load()
    }

    // === SECTION: Saved articles, history and languages ===

    private fun languageName(code: String) = languages.firstOrNull { it.code == code }?.english ?: code

    private fun showMark() {
        val key = (stack.lastOrNull() as? Page)?.key ?: return
        reader.mark = if (key in saving) getString(R.string.saving) else if (store.isSaved(key)) getString(R.string.saved_mark) else ""
    }

    private fun save(key: Key) {
        saving += key
        showMark()
        val asking = Asking() // goes on when the page is left
        work({ store.save(key, readWhole(key.lang, get(wholeUrl(key.lang, key.title), asking), System.currentTimeMillis())) }, {
            saving -= key
            shelf.saved = listOf(key) + (shelf.saved - key)
            keepShelf()
            showMark()
        }) {
            saving -= key
            showMark()
            tell(this, getString(R.string.not_saved, key.title, it))
        }
    }

    private fun askRemove(key: Key) = confirm(this, getString(R.string.remove_question, key.title)) {
        store.removeSaved(key)
        shelf.saved -= key
        keepShelf()
        showMark()
        screen.getChildAt(0)?.invalidate()
    }

    private fun keepShelf() {
        val out = try { shelfFile.startWrite() } catch (_: IOException) { return tell(this, getString(R.string.phone_full)) }
        try {
            out.write(shelf.encode().toByteArray())
            shelfFile.finishWrite(out)
        } catch (_: IOException) {
            shelfFile.failWrite(out)
            tell(this, getString(R.string.phone_full))
        }
    }

    private fun showSaved() = push(ListScreen(this, getString(R.string.saved), getString(R.string.no_saved), 0,
        { shelf.saved.map { Row(it.title, languageName(it.lang)) } }, remove = { askRemove(shelf.saved[it]) }) { push(Page(shelf.saved[it], fromSaved = true)) })

    private fun showHistory() = push(ListScreen(this, getString(R.string.history), getString(R.string.no_history), 0,
        { shelf.history.map { Row(it.title, languageName(it.lang)) } },
        listOf(getString(R.string.clear_history) to {
            confirm(this, getString(R.string.clear_question)) { shelf.history = emptyList(); keepShelf(); screen.getChildAt(0)?.invalidate() }
        }), { shelf.history -= shelf.history[it]; keepShelf(); screen.getChildAt(0)?.invalidate() }) { push(Page(shelf.history[it])) })

    private fun showLanguages() = push(ListScreen(this, getString(R.string.language), "", maxOf(0, languages.indexOfFirst { it.code == lang }),
        { languages.map { Row(it.english, it.own, if (it.code == lang) getString(R.string.chosen) else "") } }, letters = true) {
        settings.edit().putString("language", languages[it].code).apply()
        searchView = newSearchView()
        search()
    })

    // === SECTION: Menu ===

    override fun menu() = choose(this, null, buildList {
        fun add(name: Int, action: () -> Unit) = add(getString(name) to action)
        val page = stack.lastOrNull() as? Page
        if (page != null) add(R.string.search, ::search)
        add(R.string.random) { push(Page(Key(lang, ""))) }
        if (page?.article != null) {
            val key = page.key
            add(R.string.contents, ::contents)
            if (key !in saving) if (store.isSaved(key)) add(R.string.unsave) { askRemove(key) } else add(R.string.save) { save(key) }
        }
        add(R.string.saved, ::showSaved)
        add(R.string.history, ::showHistory)
        add(R.string.language, ::showLanguages)
        add(getString(R.string.clear_cache, (store.cacheSize() / 1_000_000f)) to {
            confirm(this@MainActivity, getString(R.string.cache_question)) { store.clearCache() }
        })
        add(R.string.about) { tell(this@MainActivity, assets.open("licenses.txt").bufferedReader().use { it.readText() }, getString(R.string.about)) }
        add(R.string.help, ::help)
    })

    fun help() = tell(this, getString(R.string.help_text), getString(R.string.help))
}
