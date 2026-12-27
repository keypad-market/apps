package io.github.djmcc34.lampoffour

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.write

private val PAPER = Color.parseColor("#F4EFDD")
private val GRID = Color.parseColor("#CFDCE0")
private val INK = Color.parseColor("#22303C")
private val HERE = Color.parseColor("#FFE27A")
private val HURT = Color.parseColor("#FF8A65")
private val ARROW = Color.parseColor("#C62828")
private val CLOSED = Color.parseColor("#C98A2B")
private val STEPS = listOf("north", "east", "south", "west")
private const val ROLL_TIME = 420L

/** One line of what can be done in a fight. Without [options] it can't be done with this die. */
private class Move(val label: String, val options: List<Int>)

/** A run on the screen. Everything that happens goes through [Game.choose]. */
@SuppressLint("ViewConstructor")
class GameView(private val main: MainActivity, val game: Game) : View(main) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val u get() = height / 320f

    private var side = 0 // the door that is picked while exploring
    private var line = 0 // the choice that is picked
    private var die = 0 // the die that is picked, 0 to 3
    private var target = -1 // which of the options of the move is picked, or -1 while the move is
    private var moves: List<Move> = emptyList()
    private var report: String? = null // has to be read before going on
    private var showMap = false
    private var rollStart = 0L
    private var sinceRoll = 0L // the same for a whole drawing, so that the last one always shows the real dice
    private val told = HashSet<Phase>()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        contentDescription = "Lamp of Four"
        arrived(true)
    }

    private fun news() = game.log.drop(game.newest).joinToString("\n")

    // === SECTION: Keys ===

    private fun pick(i: Int) {
        val before = game.phase
        val round = game.fight?.round
        game.choose(i)
        main.save(game)
        target = -1
        line = 0
        if (game.phase == Phase.FIGHT) {
            if (before != Phase.FIGHT || game.fight!!.round != round) report = news()
        }
        arrived(before != game.phase || game.fight?.round != round)
    }

    private fun arrived(fresh: Boolean) {
        if (game.phase == Phase.FIGHT) {
            if (game.choices.isEmpty() || fresh || game.fight!!.dice[die] == 0) die = game.fight!!.dice.let { d -> d.indices.maxByOrNull { d[it] }!! }
            if (fresh) rollStart = SystemClock.uptimeMillis()
            sortMoves()
        } else if (game.rolled > 0) rollStart = SystemClock.uptimeMillis()
        if (game.phase == Phase.GEAR) line = game.party.heroes.indexOfFirst { it.gear < 0 }.coerceAtLeast(0) // nobody gives gear away by pressing OK twice
        if (game.phase == Phase.EXPLORE) side = game.way().firstOrNull() ?: doors().first()
        if (game.lesson && told.add(game.phase)) main.lessonFor(game.phase)?.let { hint -> report = listOfNotNull(report, "The porter: $hint").joinToString("\n\n") }
        contentDescription = news()
        invalidate()
    }

    private fun doors() = game.options.filter { it.kind == 'D' }.map { it.number }
    private fun isNew(side: Int) = game.dungeon.rooms[game.room].doors[side]!!.to < 0

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_5
        val step = when (keyCode) { KeyEvent.KEYCODE_DPAD_UP -> 0; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; KeyEvent.KEYCODE_DPAD_DOWN -> 2; KeyEvent.KEYCODE_DPAD_LEFT -> 3; else -> -1 }
        if (event.repeatCount > 0) return ok || step >= 0 || keyCode == KeyEvent.KEYCODE_BACK || super.onKeyDown(keyCode, event)
        when {
            keyCode == KeyEvent.KEYCODE_SOFT_LEFT || keyCode == KeyEvent.KEYCODE_SOFT_RIGHT || keyCode == KeyEvent.KEYCODE_MENU -> main.runMenu(this)
            keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_4 -> main.showHero(game, keyCode - KeyEvent.KEYCODE_1)
            keyCode == KeyEvent.KEYCODE_STAR -> main.showLog(game)
            showMap && (ok || keyCode == KeyEvent.KEYCODE_BACK) -> showMap = false
            keyCode == KeyEvent.KEYCODE_POUND && game.phase == Phase.EXPLORE && report == null && !showMap -> walk()
            keyCode == KeyEvent.KEYCODE_BACK -> if (target >= 0) target = -1 else main.leave()
            showMap -> Unit
            report != null -> if (ok) report = null
            ok -> confirm()
            step >= 0 -> move(step)
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    /** Through all rooms that are known, up to the nearest closed door. */
    private fun walk() = game.way().dropLast(1).forEach { s -> side = s; confirm() }

    fun openMap() { showMap = true; invalidate() }

    /** Does something from the menu, such as a bandage or a change of places. */
    fun use(option: Option) = pick(game.options.indexOf(option))

    private fun confirm() {
        when (game.phase) {
            Phase.EXPLORE -> pick(game.options.indexOfFirst { it.kind == 'D' && it.number == side })
            Phase.FIGHT -> {
                val own = moves[line].options
                if (own.size == 1) pick(own[0]) else if (target >= 0) pick(own[target]) else if (own.isNotEmpty()) {
                    // Healing starts with whoever needs it most.
                    val p = game.party
                    val heals = moves[line].options.first().let { game.options[it].act!! }.let { a -> game.fight!!.expected(a, game.fight!!.foes[0]) < 0 && !(a.move >= ITEM && game.tables.things[a.move - ITEM].id == "salt") }
                    target = if (heals) own.indices.maxByOrNull { val h = game.options[own[it]].act!!.target; game.mostHealth(h) - p.health[h] }!! else 0
                }
            }
            Phase.WON, Phase.LOST -> main.runEnded()
            else -> pick(line)
        }
    }

    private fun move(step: Int) {
        val turn = if (step == 0 || step == 3) -1 else 1
        when (game.phase) {
            Phase.EXPLORE -> if (step in doors()) side = step
            Phase.FIGHT -> if (target >= 0) target = Math.floorMod(target + turn, moves[line].options.size)
            else if (step % 2 == 0) line = Math.floorMod(line + turn, moves.size)
            else {
                val dice = game.fight!!.dice
                do die = Math.floorMod(die + turn, 4) while (dice[die] == 0)
                val before = line
                sortMoves()
                line = before.coerceAtMost(moves.size - 1)
            }
            Phase.WON, Phase.LOST -> Unit
            else -> line = Math.floorMod(line + turn, game.options.size)
        }
    }

    // === SECTION: What can be done in a fight ===

    private fun sortMoves() {
        val f = game.fight!!
        val value = f.dice[die]
        val hero = f.party.heroes[f.actor].kind
        val all = ArrayList<Move>()
        fun of(move: Int) = game.options.indices.filter { game.options[it].act!!.let { a -> a.move == move && (a.die == value || move >= FLEE) } }
        all += Move("Strike ${f.strikeOf(f.actor, value)}", of(STRIKE))
        all += Move("Guard ${f.guardOf(f.actor, value)}", of(GUARD))
        val own = of(OWN)
        val much = f.ownOf(f.actor, value)
        all += Move(hero.own + if (own.isEmpty()) ": " + when (hero.id) {
            "smith" -> "needs a 5 or 6"
            "sling" -> "needs an odd die"
            "lock" -> "needs a 1 or 2"
            "survey" -> "needs 2 or more"
            "wick" -> "no oil left"
            "mender" -> if (f.party.herbs == 0) "no herbs left" else "nobody needs it"
            else -> "no other dice left"
        } else when (hero.id) {
            "smith" -> " $much, and breaks armor"
            "door" -> ": all block $much"
            "wick" -> " $much to all foes, 1 oil"
            "mender" -> ": heals $much, 1 herb"
            "sling" -> " $much, and its blows are 1 less"
            "lock" -> " $much through armor"
            "ring" -> ": new dice, all blows $much less"
            else -> ": 1, then $much more a blow"
        }, own)
        for (thing in f.party.bag.distinct()) of(ITEM + thing).let { if (it.isNotEmpty()) all += Move("${game.tables.things[thing].name} (spends a ${game.options[it[0]].act!!.die})", it) }
        of(FLEE).let { if (it.isNotEmpty()) all += Move("Flee: 1 oil, and a 4 or more", it) }
        moves = all
    }

    // === SECTION: Drawing ===

    private fun font(size: Float, color: Int, bold: Boolean = false) {
        text.textSize = size * u
        text.color = color
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun box(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) {
        fill.color = color
        canvas.drawRect(x, y, x + w, y + h, fill)
    }

    private fun fitted(s: String, room: Float) = TextUtils.ellipsize(s, text, room, TextUtils.TruncateAt.END).toString()
    private fun laid(s: String, room: Float) = StaticLayout.Builder.obtain(s, 0, s.length, text, room.toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
    private fun put(canvas: Canvas, layout: StaticLayout, x: Float, y: Float) {
        text.textAlign = Paint.Align.LEFT
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        sinceRoll = SystemClock.uptimeMillis() - rollStart
        canvas.drawColor(BACKGROUND)
        val bar = 26 * u
        val w = width.toFloat()
        val f = game.fight
        box(canvas, 0f, 0f, w, bar, HEADER)
        val hint: String
        if (showMap) {
            map(canvas, bar)
            font(14f, Color.WHITE)
            put(canvas, laid(main.getString(R.string.map_legend), w - 12 * u), 6 * u, bar + 150 * u)
            hint = "Back"
        } else when (game.phase) {
            Phase.EXPLORE -> {
                map(canvas, bar)
                heroes(canvas, bar + 144 * u, 25 * u)
                font(14f, Color.WHITE)
                val news = laid(news(), w - 12 * u)
                if (news.height > 74 * u && report == null) report = news()
                put(canvas, news, 6 * u, bar + 197 * u)
                hint = (if (isNew(side)) "Open " else "Go ") + STEPS[side]
            }
            Phase.FIGHT -> {
                for (i in f!!.foes.indices) foe(canvas, i, bar + i * 27 * u)
                heroes(canvas, bar + 108 * u, 29 * u)
                dice(canvas, f, bar + 168 * u)
                for (i in maxOf(0, line - 3)..minOf(moves.size - 1, maxOf(3, line))) {
                    val y = bar + (203 + (i - maxOf(0, line - 3)) * 16.5f) * u
                    if (i == line) box(canvas, 0f, y, w, 16.5f * u, if (target >= 0) HEADER else SELECTED)
                    val can = moves[i].options.isNotEmpty()
                    font(13.5f, if (i == line && target < 0) Color.BLACK else if (can) Color.WHITE else DIM, i == line)
                    text.write(canvas, fitted(moves[i].label, w - 30 * u), 6 * u, y + 8 * u, Paint.Align.LEFT)
                }
                // More above or below the four that fit.
                if (line > 3) triangle(canvas, w - 12 * u, bar + 211 * u, 5 * u, 0, SELECTED)
                if (maxOf(3, line) < moves.size - 1) triangle(canvas, w - 12 * u, bar + 260 * u, 5 * u, 2, if (line == 3) Color.BLACK else SELECTED)
                hint = if (target >= 0) "This one" else if (moves[line].options.isEmpty()) "" else if (moves[line].options.size > 1) "To whom?" else "Do it"
            }
            else -> hint = reading(canvas, bar)
        }
        report?.let { panel(canvas, it) }
        box(canvas, 0f, height - bar, w, bar, HEADER)
        font(15.5f, Color.WHITE)
        text.write(canvas, "Menu", 7 * u, height - bar / 2, Paint.Align.LEFT)
        text.write(canvas, if (report != null) "Go on" else hint, w - 7 * u, height - bar / 2, Paint.Align.RIGHT)
        top(canvas, bar)
        if (sinceRoll < ROLL_TIME) postInvalidateDelayed(50)
    }

    private fun top(canvas: Canvas, bar: Float) {
        val f = game.fight
        font(14f, if (game.party.oil <= 3) HURT else Color.WHITE)
        val oil = "Oil ${game.party.oil}" + if (game.party.heroes.any { it.kind.id == "mender" }) "  Herbs ${game.party.herbs}" else ""
        text.write(canvas, oil, width - 6 * u, bar / 2, Paint.Align.RIGHT)
        val room = width - 18 * u - text.measureText(oil)
        font(15f, Color.WHITE, true)
        val title = if (f != null) "Round ${f.round}" else if (game.phase == Phase.EXPLORE || showMap) (if (game.depth == 0) "Room " else "Deep ${game.depth}, room ") + game.dungeon.rooms.size else game.dungeon.rooms[game.room].name
        text.write(canvas, fitted(title, room), 6 * u, bar / 2, Paint.Align.LEFT)
    }

    /** Text that has to be read, from the bottom up as high as it needs. */
    private fun panel(canvas: Canvas, s: String) {
        font(14.5f, Color.WHITE)
        val news = laid(s, width - 20 * u)
        val high = maxOf(news.height + 14 * u, 100 * u)
        val y = height - 26 * u - high
        box(canvas, 0f, y, width.toFloat(), high, BACKGROUND)
        box(canvas, 0f, y, width.toFloat(), 2 * u, SELECTED)
        put(canvas, news, 10 * u, y + 8 * u)
    }

    /** Events, chests and all else with a text and choices. */
    private fun reading(canvas: Canvas, bar: Float): String {
        val w = width.toFloat()
        var y = bar + 8 * u
        font(15.5f, Color.WHITE)
        val news = laid(news(), w - 16 * u)
        put(canvas, news, 8 * u, y)
        y += news.height + 8 * u
        if (game.rolled > 0 && game.phase == Phase.READ) face(canvas, w / 2 - 20 * u, minOf(y + 6 * u, height - bar - 52 * u), 40 * u, game.rolled, false, 0)
        if (game.phase == Phase.WON || game.phase == Phase.LOST) {
            font(15.5f, SELECTED, true)
            put(canvas, laid("${game.embers} embers for each of the four.", w - 16 * u), 8 * u, y)
            return "Go up"
        }
        if (game.phase == Phase.READ) return "Go on"
        val two = game.phase == Phase.EVENT || game.phase == Phase.CHEST
        val row = if (two) 34 * u else 22 * u
        y = maxOf(y, height - bar - game.options.size * row)
        for ((i, option) in game.options.withIndex()) {
            val on = i == line
            if (on) box(canvas, 0f, y, w, row, SELECTED)
            font(14f, if (on) Color.BLACK else Color.WHITE, true)
            text.write(canvas, fitted(option.label, w - 12 * u), 6 * u, y + if (two) row * 0.3f else row / 2, Paint.Align.LEFT)
            font(12.5f, if (on) Color.BLACK else DIM)
            if (two) text.write(canvas, fitted(odds(i), w - 12 * u), 6 * u, y + row * 0.74f, Paint.Align.LEFT)
            y += row
        }
        return "Choose"
    }

    private fun odds(i: Int): String {
        if (game.phase == Phase.CHEST) return if (i > 0) "Nothing happens" else if (game.has("lock")) "A die, and 2 for the Locksmith" else "A die: 1, 2 trap; 6 something fine"
        val c = game.event!!.choices[i]
        if (c.roll == 0) return c.then.effects.firstOrNull { it.startsWith("oil-") }?.let { "Costs ${it.drop(4)} oil" } ?: "No die needed"
        val helper = if (c.good == "-") null else game.tables.classes.first { it.id == c.good }.name
        val need = if (c.roll == 6) "a 6" else "${c.roll} or more"
        return "Needs $need" + when { helper == null -> ""; game.has(c.good) -> ", $helper adds 2"; else -> "" }
    }

    private fun foe(canvas: Canvas, i: Int, y: Float) {
        val f = game.fight!!
        val foe = f.foes[i]
        val act = moves.getOrNull(line)?.options?.getOrNull(maxOf(0, target))?.let { game.options[it].act }
        val aimed = target >= 0 && act!!.target == i && (f.expected(act, foe) >= 0 || act.move >= ITEM && game.tables.things[act.move - ITEM].id == "salt")
        if (aimed) box(canvas, 0f, y, width.toFloat(), 27 * u, SELECTED)
        val color = if (aimed) Color.BLACK else Color.WHITE
        font(14f, color, true)
        text.write(canvas, foe.kind.name, 6 * u, y + 7.5f * u, Paint.Align.LEFT)
        var x = 6 * u + text.measureText(foe.kind.name) + 8 * u
        if (foe.armor > 0) { shield(canvas, x, y + 2.5f * u, 9 * u, if (aimed) Color.BLACK else DIM); text.write(canvas, "${foe.armor}", x + 11 * u, y + 7.5f * u, Paint.Align.LEFT); x += 24 * u }
        val harm = if (act == null || report != null || act.target >= 0 && target >= 0 && act.target != i) -1 else f.expected(act, foe)
        val left = if (harm < 0) "${foe.health}" else "${foe.health} > ${maxOf(0, foe.health - harm)}"
        text.write(canvas, left, width - 6 * u, y + 7.5f * u, Paint.Align.RIGHT)
        heart(canvas, width - 18 * u - text.measureText(left), y + 3 * u, 9 * u, if (aimed) Color.BLACK else HURT)
        font(13f, if (aimed) Color.BLACK else DIM)
        text.write(canvas, fitted(if (foe.asleep) "sleeps" else foe.plans.joinToString("; ") { intent(f, foe, it) }, width - 12 * u), 6 * u, y + 19 * u, Paint.Align.LEFT)
        box(canvas, 0f, y + 26 * u, width.toFloat(), u, HEADER)
    }

    private fun intent(f: Fight, foe: Foe, plan: Plan) = when (plan.kind) {
        'A' -> "${f.power(foe, plan)} to everybody"
        'O' -> "drinks ${plan.much} oil"
        'H' -> "heals ${plan.much}"
        'W' -> "winds up, next blow +3"
        'D' -> "dims a die"
        'C' -> "calls another"
        else -> "${f.power(foe, plan)} to ${f.name(plan.target)}"
    }

    /** Front row above, back row below. */
    private fun heroes(canvas: Canvas, y: Float, row: Float) {
        val f = game.fight
        val act = if (target >= 0) game.options[moves[line].options[target]].act!! else null
        val aimed = if (act == null || act.move == STRIKE || act.move == OWN && f!!.party.heroes[f.actor].kind.id != "mender" || act.move >= ITEM && game.tables.things[act.move - ITEM].id == "salt") -1 else act.target
        for (i in 0..3) {
            val x = i % 2 * width / 2f
            val top = y + i / 2 * row
            val on = i == aimed || aimed < 0 && f != null && i == f.actor
            box(canvas, x + u, top + u, width / 2f - 2 * u, row - 2 * u, if (on) SELECTED else HEADER)
            val color = if (on) Color.BLACK else if (game.party.health[i] <= 0) DIM else Color.WHITE
            font(13.5f, color, true)
            text.write(canvas, "${i + 1} ${game.party.heroes[i].kind.name}", x + 5 * u, top + row * 0.3f, Paint.Align.LEFT)
            font(13f, color)
            val down = game.party.health[i] <= 0
            text.write(canvas, if (down) "fallen" else "${game.party.health[i]}/${game.mostHealth(i)}", x + 17 * u, top + row * 0.74f, Paint.Align.LEFT)
            if (!down) heart(canvas, x + 5 * u, top + row * 0.74f - 4.5f * u, 9 * u, if (on) Color.BLACK else HURT)
            if (f == null || down) continue
            if (f.block[i] > 0) { shield(canvas, x + 56 * u, top + row * 0.74f - 5 * u, 9 * u, color); text.write(canvas, "${f.block[i]}", x + 67 * u, top + row * 0.74f, Paint.Align.LEFT) }
            var coming = 0
            for (foe in f.foes) if (!foe.asleep) for (p in foe.plans) if (p.kind == 'A' || p.target == i) coming += f.power(foe, p)
            if (coming <= 0) continue
            font(13f, if (on) Color.BLACK else HURT, true)
            text.write(canvas, "-${maxOf(0, coming - f.block[i])}", x + width / 2f - 6 * u, top + row * 0.74f, Paint.Align.RIGHT)
        }
    }

    private fun dice(canvas: Canvas, f: Fight, y: Float) {
        for (i in 0..3) {
            val x = (6 + i * 37) * u
            if (f.dice[i] > 0) face(canvas, x, y + 3 * u, 29 * u, f.dice[i], i == die, i)
            else { edge.color = HEADER; edge.strokeWidth = 1.5f * u; canvas.drawRoundRect(x, y + 3 * u, x + 29 * u, y + 32 * u, 5 * u, 5 * u, edge) }
        }
        font(12.5f, DIM)
        text.write(canvas, "Left, right:", width - 6 * u, y + 11 * u, Paint.Align.RIGHT)
        text.write(canvas, "pick a die", width - 6 * u, y + 25 * u, Paint.Align.RIGHT)
    }

    /** A die. Just after a roll it still tumbles. */
    private fun face(canvas: Canvas, x: Float, y: Float, size: Float, value: Int, on: Boolean, number: Int) {
        val n = if (sinceRoll < ROLL_TIME) (sinceRoll / 60 * 5 + number * 2 + value).toInt() % 6 + 1 else value
        if (on) { fill.color = SELECTED; canvas.drawRoundRect(x - 3 * u, y - 3 * u, x + size + 3 * u, y + size + 3 * u, 7 * u, 7 * u, fill) }
        fill.color = if (on) Color.WHITE else PAPER
        canvas.drawRoundRect(x, y, x + size, y + size, 5 * u, 5 * u, fill)
        if (on) { edge.color = INK; edge.strokeWidth = 1.5f * u; canvas.drawRoundRect(x, y, x + size, y + size, 5 * u, 5 * u, edge) }
        fill.color = INK
        val r = size * 0.1f
        fun dot(cx: Float, cy: Float) = canvas.drawCircle(x + size * cx, y + size * cy, r, fill)
        if (n % 2 == 1) dot(0.5f, 0.5f)
        if (n > 1) { dot(0.24f, 0.24f); dot(0.76f, 0.76f) }
        if (n > 3) { dot(0.76f, 0.24f); dot(0.24f, 0.76f) }
        if (n == 6) { dot(0.24f, 0.5f); dot(0.76f, 0.5f) }
    }

    private fun heart(canvas: Canvas, x: Float, y: Float, s: Float, color: Int) {
        path.rewind()
        path.moveTo(x + s / 2, y + s)
        path.cubicTo(x - s * 0.35f, y + s * 0.45f, x + s * 0.12f, y - s * 0.25f, x + s / 2, y + s * 0.25f)
        path.cubicTo(x + s * 0.88f, y - s * 0.25f, x + s * 1.35f, y + s * 0.45f, x + s / 2, y + s)
        fill.color = color
        canvas.drawPath(path, fill)
    }

    private fun shield(canvas: Canvas, x: Float, y: Float, s: Float, color: Int) {
        path.rewind()
        path.moveTo(x, y)
        path.lineTo(x + s, y)
        path.lineTo(x + s, y + s * 0.55f)
        path.lineTo(x + s / 2, y + s * 1.1f)
        path.lineTo(x, y + s * 0.55f)
        path.close()
        fill.color = color
        canvas.drawPath(path, fill)
    }

    // === SECTION: The map ===

    private fun map(canvas: Canvas, top: Float) {
        val c = width / MAP_WIDTH.toFloat()
        box(canvas, 0f, top, width.toFloat(), MAP_HEIGHT * c, PAPER)
        for (x in 0..MAP_WIDTH) box(canvas, x * c, top, 1f, MAP_HEIGHT * c, GRID)
        for (y in 0..MAP_HEIGHT) box(canvas, 0f, top + y * c, width.toFloat(), 1f, GRID)
        val d = game.dungeon
        val wall = 2 * u
        for ((id, room) in d.rooms.withIndex()) {
            for ((x, y) in room.cells) {
                box(canvas, x * c, top + y * c, c, c, if (id == game.room) HERE else Color.WHITE)
                for (s in 0..3) {
                    val nx = x + DX[s]
                    val ny = y + DY[s]
                    if (nx in 0 until MAP_WIDTH && ny in 0 until MAP_HEIGHT && d.roomAt(nx, ny) == id) continue
                    wall(canvas, x * c, top + y * c, c, s, 0f, 1f, wall, INK)
                }
            }
        }
        for ((id, room) in d.rooms.withIndex()) for (s in 0..3) {
            val door = room.doors[s] ?: continue
            wall(canvas, door.x * c, top + door.y * c, c, s, 0.22f, 0.78f, wall * 1.6f, if (door.to < 0) CLOSED else Color.WHITE)
            if (id == game.room && s == side && game.phase == Phase.EXPLORE && !showMap) triangle(canvas, (door.x + DX[s] + 0.5f) * c, top + (door.y + DY[s] + 0.5f) * c, c * 0.42f, s, ARROW)
            else if (door.to < 0 && game.seesBehindDoors) sign(canvas, (door.x + DX[s] + 0.5f) * c, top + (door.y + DY[s] + 0.5f) * c, door.inside)
        }
        for ((id, room) in d.rooms.withIndex()) {
            val (x, y) = room.cells[room.cells.size / 2]
            if (room.content == "last") sign(canvas, (x + 0.5f) * c, top + (y + 0.5f) * c, "last") else if (!room.done && id != game.room) sign(canvas, (x + 0.5f) * c, top + (y + 0.5f) * c, "fight")
        }
        // The party: a small lamp.
        val (x, y) = d.rooms[game.room].cells[0]
        val cx = (x + 0.5f) * c
        val cy = top + (y + 0.5f) * c
        fill.color = INK
        canvas.drawCircle(cx, cy, c * 0.38f, fill)
        fill.color = SELECTED
        canvas.drawCircle(cx, cy, c * 0.2f, fill)
    }

    private fun wall(canvas: Canvas, x: Float, y: Float, c: Float, side: Int, from: Float, to: Float, thick: Float, color: Int) {
        val t = thick / 2
        when (side) {
            0 -> box(canvas, x + c * from, y - t, c * (to - from), thick, color)
            1 -> box(canvas, x + c - t, y + c * from, thick, c * (to - from), color)
            2 -> box(canvas, x + c * from, y + c - t, c * (to - from), thick, color)
            else -> box(canvas, x - t, y + c * from, thick, c * (to - from), color)
        }
    }

    private fun triangle(canvas: Canvas, x: Float, y: Float, r: Float, side: Int, color: Int) {
        canvas.save()
        canvas.rotate(90f * side, x, y)
        path.rewind()
        path.moveTo(x, y - r)
        path.lineTo(x + r, y + r)
        path.lineTo(x - r, y + r)
        path.close()
        fill.color = color
        canvas.drawPath(path, fill)
        canvas.restore()
    }

    private fun sign(canvas: Canvas, x: Float, y: Float, what: String) {
        font(11.5f, INK, true)
        text.write(canvas, when (what) { "fight" -> "!"; "chest" -> "$"; "event" -> "?"; "quiet" -> "z"; "last" -> "L"; else -> "-" }, x, y, Paint.Align.CENTER)
    }
}
