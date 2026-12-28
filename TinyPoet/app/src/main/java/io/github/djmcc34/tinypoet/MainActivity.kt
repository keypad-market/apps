package io.github.djmcc34.tinypoet

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.AtomicFile
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import io.github.djmcc34.shared.ask
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/** Titles the model knows well: each is common in the poems it learned from. */
val THEMES = listOf("THE SEA", "NIGHT", "LOVE", "SPRING", "AUTUMN", "THE MOON", "WINTER", "HOME", "DREAMS", "THE ROSE", "STARS",
    "MORNING", "THE RIVER", "FRIENDSHIP", "THE GARDEN", "RAIN", "MEMORY", "THE WIND", "SUMMER", "BIRDS")
/** The old books, in their translators' voice, then the themes of the teacher's passages. */
val HOMER_THEMES = listOf("THE ILIAD", "THE ODYSSEY", "A TRAGEDY", "A DIALOGUE", "HESIOD AND THE HYMNS", "THE ARGONAUTS", "THE FALL OF TROY",
    "THE AENEID", "THE MAHABHARATA", "THE KALEVALA", "BEOWULF", "THE VOLSUNGS", "OSSIAN",
    "THE SEA", "BATTLE", "THE GODS", "HOMECOMING", "WRATH", "GRIEF", "A FEAST", "A JOURNEY", "FATE", "NIGHT", "THE UNDERWORLD",
    "THE HERO", "THE CITY", "FRIENDSHIP", "THE KING", "LOVE", "DEATH", "THE STORM", "JUSTICE", "WISDOM")
/** Ballads from the old books, in their own old speech, then the themes of the teacher's ballads. */
val BALLAD_THEMES = listOf("SIR PATRICK SPENS", "LORD RANDAL", "FAIR ANNIE", "ROBIN HOOD AND THE MONK", "JOHNIE ARMSTRONG",
    "SIR ANDREW BARTON", "LORD THOMAS AND FAIR ANNET",
    "TRUE LOVE", "THE SEA", "THE OUTLAW", "THE BATTLE", "THE KING", "THE FAIR MAID", "THE GHOST", "THE SOLDIER", "THE SAILOR",
    "THE HIGHWAYMAN", "THE WEDDING", "THE FAREWELL", "THE HUNT", "THE COWBOY", "THE MINER", "THE ELF QUEEN", "THE MURDER",
    "THE HARVEST", "THE WINTER NIGHT", "THE JOURNEY HOME")

/** A way of writing: its model in the assets and its titles. [ownTitle] is what a reader's own words are written under,
 * null for the words themselves. */
class Voice(val name: Int, val model: String, val themes: List<String>, val ownTitle: String?, val empty: Int)
val VOICES = listOf(Voice(R.string.voice_poet, "poet.bin", THEMES, null, R.string.empty),
    Voice(R.string.voice_homer, "homer.bin", HOMER_THEMES, "THE ODYSSEY", R.string.empty_homer),
    Voice(R.string.voice_ballads, "ballads.bin", BALLAD_THEMES, "TRUE LOVE", R.string.empty_ballads))

const val SURPRISE = "" // the model makes up the title as well
val WILDNESS = floatArrayOf(0.6f, 0.75f, 0.9f) // temperatures for Calm, Middle and Wild

class MainActivity : Activity(), PoemView.Keys {
    var poems = emptyList<Poem>()
        private set
    private lateinit var screen: FrameLayout
    private lateinit var page: PoemView
    private var list: SavedView? = null
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("state", MODE_PRIVATE) }
    private val savedFile by lazy { AtomicFile(File(filesDir, "saved.txt")) }

    private var voice = 0 // an index into VOICES
    private var theme = THEMES[0] // a title in capitals, SURPRISE, or the reader's own words as they typed them
    private var own = false
    private var wild = 1
    private var poem: Poem? = null // the one on screen, finished or not
    private var fromSaved = false // Back then returns to the saved poems

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        poems = try { Shelf.decode(savedFile.openRead().bufferedReader().use { it.readText() }) } catch (_: IOException) { emptyList() }
        voice = prefs.getInt("voice", 0).coerceIn(VOICES.indices)
        readTitle()
        wild = prefs.getInt("wild", 1).coerceIn(0, 2)
        val title = prefs.getString("title", null)
        if (title != null) poem = Poem(title, prefs.getString("text", "")!!)
        page = PoemView(this, this)
        screen = FrameLayout(this).apply { addView(page) }
        setContentView(screen)

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
        showPoem()
        page.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onPause() {
        super.onPause()
        keep()
    }

    override fun onStop() {
        super.onStop()
        visible = false // stops the writing; what is written stays
    }

    override fun onDestroy() {
        super.onDestroy()
        wanted++
        worker.shutdown()
    }

    // Each voice remembers its own title. The first keeps the keys of version 1.0.
    private fun key(name: String) = if (voice == 0) name else name + voice

    private fun readTitle() {
        theme = prefs.getString(key("theme"), VOICES[voice].themes[0])!!
        own = prefs.getBoolean(key("own"), false)
    }

    // A saved string must not end with a line break: that crashed Meditate.
    private fun keep() = prefs.edit().putString(key("theme"), theme).putBoolean(key("own"), own).putInt("voice", voice).putInt("wild", wild)
        .putString("title", poem?.title).putString("text", poem?.text?.trimEnd()).apply()

    private fun themeName() = when {
        own -> "“$theme”"
        theme == SURPRISE -> getString(R.string.surprise)
        else -> titleCase(theme)
    }

    private fun showPoem() {
        val p = poem
        page.title = p?.title ?: themeName()
        page.text = p?.text.orEmpty()
        page.empty = if (writing) getString(R.string.thinking) else getString(VOICES[voice].empty, themeName())
        page.info = when {
            writing -> ""
            p != null && p in poems -> getString(R.string.star_saved)
            p != null -> getString(R.string.star_save)
            else -> ""
        }
        page.hint = getString(if (writing) R.string.ok_stop else R.string.ok_write)
    }

    // === SECTION: Writing ===

    private val worker = Executors.newSingleThreadExecutor()
    private var poet: Poet? = null // only the worker touches these two
    private var loaded = ""
    @Volatile private var visible = false
    @Volatile private var wanted = 0 // counts up, so that older work knows it isn't wanted anymore
    private var writing = false

    override fun ok() {
        if (writing) {
            wanted++
            return
        }
        val my = ++wanted
        writing = true
        fromSaved = false
        val words = ownWords()
        var title = if (own) titleCase(theme) else if (theme == SURPRISE) "…" else titleCase(theme)
        poem = Poem(title, words)
        page.toStart()
        showPoem()
        val speaker = VOICES[voice]
        // A title the model never saw would lead nowhere, so Homer carries your words on under a book's title
        val prompt = if (theme == SURPRISE && !own) "#" else "#" + (if (own) speaker.ownTitle ?: theme.uppercase() else theme) + "\n" + words
        val temperature = WILDNESS[wild]
        val random = Random(System.nanoTime())
        val stop = { wanted != my || !visible }
        worker.execute {
            val text = try {
                if (loaded != speaker.model) poet = null // one model in memory at a time
                val poet = poet ?: Poet(Model(assets.open(speaker.model).use { it.readBytes() }),
                    Filter(assets.open("blocklist.txt").bufferedReader().use { it.readText() })).also { poet = it; loaded = speaker.model }
                var start = prompt
                if (start == "#") {
                    val made = poet.write(start, temperature, random, oneLine = true, stop = stop).trim()
                    title = titleCase(made.trimEnd('.', ',', ';', ':', '-').ifEmpty { "Untitled" })
                    start = "#$made\n"
                    main.post { if (wanted == my) { poem = Poem(title, ""); showPoem() } }
                }
                val began = SystemClock.elapsedRealtime()
                val written = poet.write(start, temperature, random, stop = stop, show = ::shown)
                val ms = SystemClock.elapsedRealtime() - began
                Log.i("TinyPoet", "${written.length} letters in $ms ms, ${written.length * 1000 / maxOf(1, ms)} a second")
                words + written
            } catch (e: IOException) {
                null
            }
            main.post {
                if (writing) { // a new poem can't start before this
                    writing = false
                    poem = text?.trimEnd()?.let { Poem(title, it) }
                    if (text == null) tell(this, getString(R.string.broken))
                    showPoem()
                    keep()
                }
            }
        }
    }

    // The space ends the last word, so "cat" stays a cat and doesn't become "cataract"
    private fun ownWords() = if (own) theme.trimEnd() + " " else ""

    // The newest text from the worker; the screen takes it at most 25 times a second, so that laying it out doesn't slow the poet.
    private val latest = AtomicReference<String?>(null)

    private fun shown(t: String) {
        val my = wanted
        if (latest.getAndSet(t) == null) main.postDelayed({
            val text = latest.getAndSet(null)
            if (writing && wanted == my && text != null) page.text = ownWords() + text
        }, 40)
    }

    override fun save() {
        val p = poem ?: return
        if (writing || p.text.isBlank()) return
        if (p in poems) return tell(this, getString(R.string.already))
        poems = listOf(p) + poems
        if (!store()) poems = poems.drop(1)
        showPoem()
    }

    private fun store(): Boolean {
        val out = try { savedFile.startWrite() } catch (_: IOException) { null } ?: return false.also { tell(this, getString(R.string.not_saved)) }
        return try {
            out.write(Shelf.encode(poems).toByteArray())
            savedFile.finishWrite(out)
            true
        } catch (_: IOException) {
            savedFile.failWrite(out)
            tell(this, getString(R.string.not_saved))
            false
        }
    }

    // === SECTION: Menus and lists ===

    override fun menu() {
        choose(this, null, buildList {
            add(getString(R.string.saved_count, poems.size) to { open() })
            add(getString(R.string.voice_is, getString(VOICES[voice].name)) to ::chooseVoice)
            add(getString(R.string.theme_is, themeName()) to ::chooseTheme)
            add(getString(R.string.wild_is, wildName(wild)) to ::chooseWild)
            add(getString(R.string.licenses) to ::licenses)
            add(getString(R.string.help) to ::help)
        })
    }

    override fun back() {
        if (writing) wanted++ else if (fromSaved) open() else finish()
    }

    private fun wildName(i: Int) = getString(listOf(R.string.calm, R.string.middle, R.string.wild)[i])

    private fun chooseVoice() {
        choose(this, getString(R.string.voice), VOICES.mapIndexed { i, v -> getString(v.name) to { setVoice(i) } })
    }

    private fun setVoice(i: Int) {
        if (writing) wanted++
        keep() // the title of the voice being left
        voice = i
        readTitle()
        if (!writing) { poem = null; showPoem() }
        keep()
    }

    private fun chooseTheme() {
        choose(this, getString(R.string.theme), buildList {
            add(getString(R.string.surprise) to { setTheme(SURPRISE, false) })
            add(getString(R.string.own_words) to {
                ask(this@MainActivity, getString(R.string.own_words), if (own) theme else "", false, 40) { typed ->
                    val clean = typed.filter { it.isLetter() || it in " ,.;:!?'-" }.replace(Regex(" +"), " ").trim()
                    if (clean.isNotEmpty()) setTheme(clean, true)
                }
            })
            VOICES[voice].themes.forEach { t -> add(titleCase(t) to { setTheme(t, false) }) }
        })
    }

    private fun setTheme(t: String, words: Boolean) {
        theme = t
        own = words
        keep()
        if (writing) wanted++
        if (!writing) { poem = null; showPoem() }
    }

    private fun chooseWild() {
        choose(this, getString(R.string.how_wild), (0..2).map { i -> wildName(i) to { wild = i; keep() } })
    }

    private fun open() {
        if (writing) wanted++
        list?.let(screen::removeView)
        val view = SavedView(this)
        list = view
        page.visibility = View.GONE
        screen.addView(view)
        view.requestFocus()
    }

    fun closeList() {
        fromSaved = false
        list?.let(screen::removeView)
        list = null
        page.visibility = View.VISIBLE
        page.requestFocus()
        showPoem()
    }

    fun read(p: Poem) {
        poem = p
        page.toStart()
        page.follow = false
        closeList()
        fromSaved = true
    }

    fun askDelete(p: Poem) = confirm(this, getString(R.string.delete_question, p.title)) {
        val before = poems
        poems = poems - p
        if (!store()) poems = before
        list?.invalidate()
    }

    fun help() = tell(this, getString(R.string.help_text), getString(R.string.help))

    private fun licenses() = tell(this, assets.open("licenses.txt").bufferedReader().use { it.readText() }, getString(R.string.licenses))
}
