package io.github.djmcc34.lampoffour

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.confirm
import io.github.djmcc34.shared.tell

/** The four who teach the game: Doorkeeper and Smith in front, Mender and Slinger behind. */
private val LESSON = listOf(1, 0, 3, 4)
private const val LESSON_SEED = 4L

/** Which screen is shown, and what is kept. */
class MainActivity : Activity() {
    lateinit var tables: Tables
        private set
    private var rules = 0
    private lateinit var prefs: SharedPreferences
    lateinit var roster: Roster
        private set

    /** The run that can be gone on with, if there is one. */
    var run: Game? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tables = Tables { name -> assets.open(name).bufferedReader().use { it.readText() } }
        rules = rulesOf(tables)
        prefs = getSharedPreferences("lamp", MODE_PRIVATE)
        roster = Roster.decode(prefs.getString("roster", null), tables.classes.size)
        restore()
        title()

        // TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels.
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        val softKeys = resources.getIdentifier("decor_menu_bar", "id", "android")
        window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
    }

    private fun show(view: View) {
        setContentView(view)
        view.requestFocus()
    }

    fun title() = show(TitleView(this))
    fun eight() = show(EightView(this))
    fun party() = show(PartyView(this))

    // === SECTION: What is kept ===

    private fun restore() {
        val text = prefs.getString("run", null) ?: return
        run = runCatching { SavedRun.decode(text, rules)?.replay(tables) }.getOrNull()?.takeIf { it.options.isNotEmpty() }
        if (run != null) return
        // An update has changed the rules, so that the run can't be played again up to where it was. What was found counts.
        runCatching { SavedRun.decode(text, null)!!.let { roster.finish(it.members.map { m -> m.kind }, prefs.getInt("embers", 0), false, it.depth, it.lesson) } }
        prefs.edit().remove("run").remove("embers").putString("roster", roster.encode()).apply()
    }

    fun save(game: Game) {
        if (game.options.isEmpty()) return finishRun(game, game.phase == Phase.WON)
        val members = game.members
        prefs.edit().putString("run", SavedRun(game.seed, game.depth, game.lesson, members, game.choices).encode(rules)).putInt("embers", game.embers).apply()
    }

    private fun finishRun(game: Game, won: Boolean) {
        roster.finish(game.members.map { it.kind }, game.embers, won, game.depth, game.lesson)
        run = null
        prefs.edit().remove("run").remove("embers").putString("roster", roster.encode()).apply()
    }

    fun giveUp() { run?.let { finishRun(it, false) } }

    fun rise(i: Int, skill: Boolean) {
        roster.rise(i, skill)
        prefs.edit().putString("roster", roster.encode()).apply()
    }

    // === SECTION: Runs ===

    fun start(party: List<Int>, depth: Int, lesson: Boolean = false, seed: Long = System.nanoTime() and 0xffffff) {
        val game = Game(tables, seed, party.map { Member(it, if (lesson) 0 else roster.tough[it], if (lesson) 0 else roster.skilled[it]) }, depth, lesson)
        run = game
        save(game)
        show(GameView(this, game))
    }

    fun startLesson() = start(LESSON, 0, true, LESSON_SEED)
    fun goOn() = show(GameView(this, run!!))
    fun leave() = title()
    fun runEnded() = eight()

    /** What the old porter says the first time that something happens in the lesson. */
    fun lessonFor(phase: Phase): String? = when (phase) {
        Phase.EXPLORE -> R.string.lesson_explore
        Phase.FIGHT -> R.string.lesson_fight
        Phase.EVENT -> R.string.lesson_event
        Phase.CHEST -> R.string.lesson_chest
        Phase.QUIET -> R.string.lesson_quiet
        Phase.GEAR -> R.string.lesson_gear
        Phase.LAST -> R.string.lesson_last
        else -> null
    }?.let(::getString)

    // === SECTION: Menus ===

    fun runMenu(view: GameView) {
        val game = view.game
        val all = ArrayList<Pair<String, () -> Unit>>()
        val things = game.options.filter { it.kind == 'I' || it.kind == 'B' }
        if (things.isNotEmpty()) all += "Heal or refill" to { choose(this, "Heal or refill", things.map { o ->
            val hurt = game.party.heroes.indexOfFirst { o.label.endsWith(it.kind.name) }
            o.label + (if (hurt < 0) "" else ", ${game.party.health[hurt]} of ${game.mostHealth(hurt)}") to { view.use(o) }
        }) }
        val places = game.options.filter { it.kind == 'S' }
        if (places.isNotEmpty()) all += "Change places" to { choose(this, "Change places", places.map { o -> o.label to { view.use(o) } }) }
        all += "Party and bag" to { tell(this, party(game), "Party and bag") }
        all += "Map" to { view.openMap() }
        all += "Dice log" to { showLog(game) }
        all += "Rules" to { rules() }
        all += "Save and leave" to { title() }
        if (game.options.isNotEmpty()) all += "Give up this run" to { confirm(this, "Give up this run? The embers you found are kept.") { giveUp(); eight() } }
        all += "Help" to { help() }
        choose(this, null, all)
    }

    fun menu() = choose(this, null, listOf("Rules" to { rules() }, "Licenses" to { tell(this, asset("licenses.txt"), "Licenses") }, "Help" to { help() }))

    private fun asset(name: String) = assets.open(name).bufferedReader().use { it.readText() }
    fun rules() = tell(this, asset("rules.txt"), "Rules")
    fun help() = tell(this, getString(R.string.help_text), "Help")

    fun showLog(game: Game) = tell(this, game.log.takeLast(60).reversed().joinToString("\n\n"), "Latest first")

    private fun gear(g: Int) = tables.things[g].let { "${it.name}: ${it.about}" }

    fun about(kind: Int, tough: Int, skilled: Int) = tables.classes[kind].let { c ->
        "${c.about}\n\nLevel ${1 + tough + skilled}, health ${c.health + 2 * tough}" + if (skilled > 0) ", ${c.own} $skilled stronger" else ""
    }

    fun showHero(game: Game, i: Int) {
        val hero = game.party.heroes[i]
        val now = "Health ${game.party.health[i]} of ${game.mostHealth(i)}. " + if (i < 2) "In front." else "Behind: strikes 1 less."
        tell(this, "$now\n\n${about(game.members.first { tables.classes[it.kind] === hero.kind }.kind, hero.tough, hero.skilled)}" + if (hero.gear < 0) "" else "\n\n${gear(hero.gear)}", hero.kind.name)
    }

    private fun party(game: Game): String {
        val p = game.party
        val heroes = p.heroes.indices.joinToString("\n") { i -> "${i + 1} ${p.heroes[i].kind.name}, ${p.health[i]} of ${game.mostHealth(i)}" + if (p.heroes[i].gear < 0) "" else "\n   ${gear(p.heroes[i].gear)}" }
        val bag = if (p.bag.isEmpty()) "The bag is empty." else "In the bag, ${p.bag.size} of $BAG:\n" + p.bag.joinToString("\n") { gear(it) }
        return "$heroes\n\n$bag\n\nEmbers: ${game.embers}. Run number ${game.seed}."
    }
}
