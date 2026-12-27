package io.github.djmcc34.lampoffour

import android.annotation.SuppressLint
import android.view.KeyEvent
import io.github.djmcc34.shared.Row
import io.github.djmcc34.shared.RowsView
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.tell

/** The first screen. */
@SuppressLint("ViewConstructor")
class TitleView(private val main: MainActivity) : RowsView(main) {
    private val rows = ArrayList<Pair<Row, () -> Unit>>()
    override val title = "Lamp of Four"
    override val info = main.roster.wins.let { if (it == 0) "" else if (it == 1) "1 lamp lit" else "$it lamps lit" }
    override val okHint = "Choose"
    override val count get() = rows.size

    init {
        val run = main.run
        if (run != null) rows += Row("Go on", if (run.lesson) "The first walk" else "Room ${run.dungeon.rooms.size}, oil ${run.party.oil}, embers ${run.embers}") to { main.goOn() }
        val lesson = Row("The first walk", "Learn the game in five minutes") to { fresh { main.startLesson() } }
        if (!main.roster.learned) rows += lesson
        rows += Row("New run", "Choose four, and go down") to { fresh { main.party() } }
        rows += Row("The eight", "Who they are, and new levels") to { main.eight() }
        if (main.roster.learned) rows += lesson
        rows += Row("Rules", "Dice, fights, the lamp") to { main.rules() }
    }

    /** Starting anew ends the run that is still open. */
    private fun fresh(action: () -> Unit) {
        if (main.run == null) action() else choose(context, null, listOf("Go on with the old run" to { main.goOn() }, "Give it up, keep its embers" to { main.giveUp(); action() }), "There is still a run going.")
    }

    override fun row(i: Int) = rows[i].first
    override fun open() = rows[selected].second()
    override fun showMenu() = main.menu()
    override fun back() = main.finish()
}

/** Choosing four. The first two stand in front. */
@SuppressLint("ViewConstructor")
class PartyView(private val main: MainActivity) : RowsView(main) {
    private val picked = ArrayList<Int>()
    override val title get() = if (picked.size < 2) "Who goes in front?" else if (picked.size < 4) "And behind?" else "Ready"
    override val info get() = "${picked.size} of 4"
    override val okHint get() = if (selected == 8) "Go down" else if (selected in picked) "Not this one" else if (picked.size < 4) "Take along" else ""
    override val count get() = if (picked.size == 4) 9 else 8

    override fun row(i: Int): Row {
        if (i == 8) return Row("Go down", picked.joinToString { main.tables.classes[it].name })
        val at = picked.indexOf(i)
        return Row(main.tables.classes[i].name, "Level ${main.roster.level(i)}, health ${main.tables.classes[i].health + 2 * main.roster.tough[i]}", if (at < 0) "" else if (at < 2) "FRONT" else "BEHIND", at >= 0)
    }

    override fun open() {
        if (selected < 8) {
            if (!picked.remove(selected) && picked.size < 4) { picked += selected; if (picked.size == 4) selected = 8 }
            return
        }
        val deepest = main.roster.deepest
        if (deepest == 0) return main.start(picked, 0)
        choose(context, "How deep?", (deepest downTo 0).map { d -> (if (d == 0) "The Lampworks" else "$d deeper: stronger foes") to { main.start(picked, d) } })
    }

    override fun press(keyCode: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_STAR || selected == 8) return false
        about()
        return true
    }

    private fun about() = tell(context, main.about(selected, main.roster.tough[selected], main.roster.skilled[selected]), main.tables.classes[selected].name)
    override fun showMenu() = if (selected == 8) main.menu() else choose(context, null, listOf("About the ${main.tables.classes[selected].name} (*)" to { about() }, "Rules" to { main.rules() }, "Help" to { main.help() }))
    override fun back() = main.title()
}

/** The eight between the runs: levels are bought here. */
@SuppressLint("ViewConstructor")
class EightView(private val main: MainActivity) : RowsView(main) {
    override val title = "The eight"
    override val info = main.roster.runs.let { if (it == 1) "1 run" else "$it runs" }
    override val okHint get() = if (main.roster.canRise(selected)) "New level" else "About"
    override val count = 8

    override fun row(i: Int): Row {
        val r = main.roster
        val level = r.level(i)
        return Row(main.tables.classes[i].name, "Level $level, ${r.embers[i]} embers" + if (level < TOP_LEVEL) ", needs ${price(level)}" else "", if (r.canRise(i)) "RISE" else "")
    }

    override fun open() {
        val i = selected
        val c = main.tables.classes[i]
        val r = main.roster
        val about = main.about(i, r.tough[i], r.skilled[i])
        if (!r.canRise(i)) return tell(context, about, c.name)
        choose(context, null, listOfNotNull(
            if (r.tough[i] < TWICE) "2 more health" to { main.rise(i, false); invalidate() } else null,
            if (r.skilled[i] < TWICE) "${c.own} gets stronger" to { main.rise(i, true); invalidate() } else null,
            "Later" to { }), about)
    }

    override fun showMenu() = main.menu()
    override fun back() = main.title()
}
