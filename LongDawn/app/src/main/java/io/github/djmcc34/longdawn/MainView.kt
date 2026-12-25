package io.github.djmcc34.longdawn

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import kotlin.math.floor
import kotlin.math.round

// === SECTION: Setup ===

/** On the map of the world, where there is no room for trees and chests. */
private val OVERVIEW_FOREST = Color.parseColor("#2F7B3F")
private val FIND = Color.parseColor("#7A2FA0")

/** "game" held the 10 x 10 worlds of version 0.1. */
private const val SAVE_KEY = "world"

/** Cells across the screen, and how close to its edge the cursor gets before the map scrolls. */
private const val SPAN = 10
private const val MARGIN = 3

/** Choices that fit on the city screen. */
private const val ROWS = 4

/** Milliseconds it takes to show what moved. */
private const val SLIDE = 300L

/** Draws the map or the city, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class MainView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("longdawn", Context.MODE_PRIVATE)
    private var game = prefs.getString(SAVE_KEY, null)?.let { Game.load(it) } ?: Game.new()
    private var cursor = 0

    /** The units that get the next order. They share a cell and a kind, so the first one speaks for all. */
    private var group = emptyList<Piece>()
    private val selected get() = group.firstOrNull()
    /** The guards that 0 just woke; any other key forgets them, and then they are units like all others. */
    private var woken = emptyList<Piece>()

    /** Top left cell of the visible part of the map. */
    private var topRow = 0
    private var leftCol = 0

    /** The city on screen, or null for the map. */
    private var open: City? = null

    /** The list of technologies is on screen. */
    private var learning = false

    /** The whole world is on screen, instead of the part around the cursor. */
    private var overview = false
    private var choice = 0

    /** The cells each unit walked over, for as long as that is shown, and since when: 0 until the first drawing. */
    private var paths = emptyMap<Piece, List<Int>>()
    private var began = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val sprite = Paint().apply { isFilterBitmap = false }
    private val place = RectF()
    private val art = Art()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        start()
    }

    private fun start() {
        open = null
        learning = false
        overview = false
        group = emptyList()
        cursor = game.myCities.firstOrNull()?.cell ?: game.myPieces.firstOrNull()?.cell ?: 0
        selectIdle()
    }

    private fun changed() {
        // Only what the player can see all the way.
        paths = game.steps.groupBy { it.piece }.mapValues { (_, steps) -> steps.map { it.from }.take(1) + steps.map { it.to } }
            .filter { (piece, path) -> piece in game.pieces && path.all { game.isSeen(it) } }
        began = 0
        prefs.edit().putString(SAVE_KEY, game.save()).apply()
        invalidate()
    }

    private fun selectIdle() {
        group = game.pieces.filter { it.idle }.minByOrNull { Game.distance(it.cell, cursor) }?.let { game.mates(it) }.orEmpty()
        selected?.let { cursor = it.cell }
    }

    // === SECTION: Keys ===

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        if (first) game.news.clear()
        if (keyCode != KeyEvent.KEYCODE_0) woken = emptyList()
        still()
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> move(-1, 0)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> move(1, 0)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> move(0, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> move(0, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (first) {
                if (overview) overview = false else if (learning) learn() else if (open != null) build() else act()
            }
            KeyEvent.KEYCODE_SOFT_RIGHT -> if (first) {
                if (overview) overview = false else if (open != null || learning) close() else next()
            }
            KeyEvent.KEYCODE_1 -> if (first && open == null && !learning) overview = !overview
            KeyEvent.KEYCODE_STAR -> if (first && open == null && !learning) nextCity()
            KeyEvent.KEYCODE_0 -> if (first && open == null && !learning && !overview) guardOrWake()
            KeyEvent.KEYCODE_POUND -> if (first && open == null && !learning && !overview) oneOrAll()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            KeyEvent.KEYCODE_BACK -> when {
                overview -> overview = false
                open != null || learning -> close()
                selected != null -> group = emptyList()
                else -> return super.onKeyDown(keyCode, event)
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    /** Nobody has to wait for units to get where they already are. */
    private fun still() {
        paths = emptyMap()
        game.steps.clear()
        game.fights.clear()
    }

    private fun move(dRow: Int, dCol: Int) {
        val choices = if (learning) game.learnable.size else open?.let { options(it).size }
        if (choices != null) {
            choice = (choice + dRow).coerceIn(0, choices - 1)
            return
        }
        val step = if (overview) 4 else 1
        val row = (cursor / SIZE + dRow * step).coerceIn(0, SIZE - 1)
        val col = (cursor % SIZE + dCol * step).coerceIn(0, SIZE - 1)
        cursor = row * SIZE + col
    }

    private fun nextCity() {
        val cities = game.myCities
        if (cities.isEmpty()) return
        group = emptyList()
        cursor = cities[(cities.indexOfFirst { it.cell == cursor } + 1) % cities.size].cell
    }

    /** From all of a kind to one unit, to everyone here, and back to the kind. */
    private fun oneOrAll() {
        val piece = selected ?: return
        val mates = game.mates(piece)
        val company = game.company(piece)
        group = when {
            group.size > mates.size -> mates
            group.size > 1 -> group.take(1)
            company.size > mates.size -> mates + (company - mates.toSet())
            else -> mates
        }
    }

    /** Pressed again and again, goes through the guards one kind at a time and leaves the others on guard. */
    private fun guardOrWake() {
        val next = if (woken.isEmpty() && selected != null) emptyList() else nextGuards()
        if (next.isEmpty() && selected == null) return
        for (piece in woken.ifEmpty { group }) piece.guard = true
        woken = next
        if (next.isEmpty()) selectIdle() else take(next[0]) { it.guard }
        changed()
    }

    /** By kind, so passengers come before the ships they are on. */
    private fun guards() = game.myPieces.filter { it.cell == cursor && it.guard }.sortedBy { it.kind }

    private fun nextGuards(): List<Piece> {
        val left = guards().filter { woken.isEmpty() || it.kind > woken[0].kind }
        return left.filter { it.kind == left[0].kind }
    }

    // === SECTION: Orders ===

    /** What OK does at the cursor. Also decides the hint, so the two can't disagree. */
    private enum class Action(val hint: Int) {
        FOUND(R.string.ok_found), AIM(R.string.aim), GO(R.string.ok_go), ATTACK(R.string.ok_attack), SELECT(R.string.ok_select), STOP(R.string.ok_stop), UNLOAD(R.string.ok_unload),
        CITY(R.string.ok_city), NONE(R.string.ok_none)
    }

    private fun action(): Action {
        val piece = selected
        return when {
            piece != null && piece.cell == cursor -> when {
                game.canFound(piece) -> Action.FOUND
                myCityAt(cursor) != null -> Action.CITY
                piece.kind == Kind.BOAT && game.aboard(cursor).any { it.moves > 0 } -> Action.UNLOAD
                else -> Action.AIM
            }
            piece != null -> when {
                group.all { game.route(it, cursor).isEmpty() } -> Action.NONE
                game.tribeAt(cursor) != null -> Action.ATTACK
                else -> Action.GO
            }
            // Units before the city: OK again on a selected unit opens the city, so both can be reached.
            pieceToSelect() != null -> Action.SELECT
            myCityAt(cursor) != null -> Action.CITY
            walking() != null -> Action.STOP
            else -> Action.NONE
        }
    }

    private fun myCityAt(cell: Int) = game.cityAt(cell)?.takeIf { it.owner == PLAYER }

    /** Guards come last, and never in a city: there OK should open the city without waking them. */
    private fun pieceToSelect(): Piece? {
        val here = game.myPieces.filter { it.cell == cursor && it.moves > 0 }
        return here.firstOrNull { it.idle } ?: here.firstOrNull { !it.guard } ?: here.firstOrNull().takeIf { myCityAt(cursor) == null }
    }

    private fun walking() = game.myPieces.firstOrNull { it.cell == cursor && it.target != -1 }

    private fun act() {
        val piece = selected
        when (action()) {
            Action.FOUND -> game.foundCity(piece!!)?.let {
                group = emptyList()
                openCity(it)
            }
            Action.GO -> send()
            Action.ATTACK -> {
                val tribe = game.tribeAt(cursor)!!
                if (!game.atWar(tribe)) {
                    confirm(context.getString(R.string.confirm_war, tribeName(tribe))) {
                        send()
                        changed()
                    }
                    return
                }
                send()
            }
            Action.SELECT -> pieceToSelect()!!.let { piece ->
                val guard = piece.guard
                take(piece) { it.moves > 0 && it.guard == guard }
            }
            // Stays selected, so it can be sent somewhere else right away.
            Action.STOP -> take(walking()!!) { it.target != -1 }
            Action.UNLOAD -> take(game.aboard(cursor).first { it.moves > 0 }) { it.moves > 0 }
            Action.CITY -> openCity(myCityAt(cursor)!!)
            Action.AIM, Action.NONE -> return
        }
        changed()
    }

    /** Picks up [piece] and its mates. Those that were told to wait or walk are only disturbed if [piece] was too. */
    private fun take(piece: Piece, which: (Piece) -> Boolean) {
        if (!piece.idle) for (it in game.myPieces) if (it.cell == piece.cell && it.kind == piece.kind && which(it)) {
            it.target = -1
            it.waiting = false
            it.guard = false
        }
        group = game.mates(piece)
    }

    private fun send() {
        // In a fight the strongest go first, so that the others meet weakened defenders.
        for (piece in group.sortedByDescending { game.strength(it, cursor) }) game.send(piece, cursor)
        // Whoever has moves left goes on together.
        val ready = group.firstOrNull { it in game.pieces && it.idle }
        if (ready == null) return selectIdle()
        cursor = ready.cell
        group = group.filter { it in game.pieces && it.idle && it.cell == cursor }
    }

    private fun cityToOrder() = game.myCities.firstOrNull { it.building == null }

    /** The right soft key: leads through everything that needs an order, then ends the turn. */
    private fun next() {
        when {
            selected != null -> {
                for (piece in group) piece.waiting = true
                selectIdle()
            }
            game.pieces.any { it.idle } -> selectIdle()
            cityToOrder() != null -> openCity(cityToOrder()!!)
            mustLearn() -> openLearning()
            game.isLost -> chooseLevel()
            else -> {
                game.endTurn()
                selectIdle()
                for (news in game.news) when (news.event) {
                    Event.WON_CITIES -> tell(context.getString(R.string.won_cities_long))
                    Event.WON_TECHS -> tell(context.getString(R.string.won_techs_long))
                    Event.LEADER -> tell(context.getString(R.string.leader_long, tribeName(news.tribe), game.citiesToRule))
                    Event.LEADER_WON -> tell(context.getString(R.string.leader_won_long, tribeName(news.tribe)))
                    else -> {}
                }
            }
        }
        changed()
    }

    private fun nextLabel() = when {
        open != null || learning || overview -> R.string.map
        selected != null -> R.string.skip
        game.pieces.any { it.idle } -> R.string.next_unit
        cityToOrder() != null -> R.string.city
        mustLearn() -> R.string.learn
        game.isLost -> R.string.new_game
        else -> R.string.end_turn
    }

    private fun openCity(city: City) {
        open = city
        cursor = city.cell
        choice = if (city.auto) 0 else maxOf(0, options(city).indexOf(city.building))
    }

    /** Null lets the city decide. */
    private fun options(city: City) = listOf(null) + game.choices(city)

    private fun mustLearn() = game.research == null && game.learnable.isNotEmpty() && game.myCities.isNotEmpty()

    private fun openLearning() {
        learning = true
        overview = false
        choice = maxOf(0, game.learnable.indexOf(game.research))
    }

    /** Points are kept when switching. */
    private fun learn() {
        game.research = game.learnable[choice]
        close()
        changed()
    }

    private fun close() {
        open = null
        learning = false
        selectIdle()
    }

    private fun build() {
        val city = open!!
        val build = options(city)[choice]
        city.auto = build == null
        if (build == null) game.decide(city) else city.building = build
        close()
        changed()
    }

    // === SECTION: Dialogs ===

    private fun showMenu() {
        val leaver = selected?.takeIf { open == null && !learning && game.canDismiss(it) }
        val items = listOfNotNull(
            R.string.learn.takeIf { game.learnable.isNotEmpty() && game.myCities.isNotEmpty() },
            R.string.peace.takeIf { enemies().isNotEmpty() },
            R.string.dismiss.takeIf { leaver != null }, R.string.goals, R.string.help, R.string.new_game)
        AlertDialog.Builder(context).setItems(items.map { context.getString(it) }.toTypedArray()) { _, item ->
            when (items[item]) {
                R.string.learn -> {
                    open = null
                    openLearning()
                    invalidate()
                }
                R.string.peace -> showPeace()
                R.string.dismiss -> confirm(context.getString(R.string.confirm_dismiss, unitName(leaver!!.kind))) {
                    game.dismiss(leaver)
                    group = group - leaver
                    if (group.isEmpty()) selectIdle()
                    changed()
                }
                R.string.goals -> tell(context.getString(R.string.goals_text, game.myCities.size, game.citiesToWin,
                    game.techs.size, Tech.entries.size, game.army, game.fedFree, resources.getStringArray(R.array.levels)[game.level.ordinal]) +
                    if (game.leader == 0) "" else context.getString(R.string.goals_leader, tribeName(game.leader), game.townsOf(game.leader), game.citiesToRule))
                R.string.help -> tell(context.getString(R.string.help_text))
                else -> chooseLevel()
            }
        }.show()
    }

    private fun enemies() = (1..TRIBES).filter { game.atWar(it) && game.hasMet(it) }

    private fun showPeace() {
        val tribes = enemies()
        val moods = tribes.map { context.getString(if (game.wantsPeace(it)) R.string.mood_ready else R.string.mood_angry, tribeName(it)) }
        AlertDialog.Builder(context).setItems(moods.toTypedArray()) { _, item ->
            game.askForPeace(tribes[item])
            changed()
        }.show()
    }

    private fun chooseLevel() {
        AlertDialog.Builder(context).setItems(R.array.levels_about) { _, item -> confirmNew(Level.entries[item]) }.show()
    }

    private fun confirmNew(level: Level) = confirm(context.getString(R.string.confirm_new)) {
        game = Game.new(level = level)
        start()
        changed()
    }

    private fun confirm(message: String, action: () -> Unit) {
        AlertDialog.Builder(context)
            .setMessage(message)
            .setPositiveButton(R.string.yes) { _, _ -> action() }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun tell(message: String) {
        AlertDialog.Builder(context)
            .setMessage(message)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    // === SECTION: Screen ===

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val bar = height * 0.08f
        val pad = width * 0.03f
        text.color = Color.WHITE
        text.textSize = bar * 0.64f
        drawText(canvas, context.getString(R.string.turn, game.turn), pad, bar / 2, Paint.Align.LEFT)
        val city = open
        if (city != null) {
            drawText(canvas, cityName(city.id), width / 2f, bar / 2, Paint.Align.CENTER)
            drawText(canvas, people(city.people), width - pad, bar / 2, Paint.Align.RIGHT)
            drawCity(canvas, city, bar, pad)
        } else {
            // The map, or the technologies.
            if (game.myCities.isNotEmpty()) {
                drawText(canvas, people(game.myCities.sumOf { it.people }), width - pad, bar / 2, Paint.Align.RIGHT)
            }
            if (learning) drawLearning(canvas, bar, pad) else if (overview) drawOverview(canvas, bar, pad) else drawMap(canvas, bar, pad)
        }

        text.textSize = bar * 0.64f
        text.color = Color.WHITE
        val y = height - bar / 2
        drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
        drawText(canvas, context.getString(nextLabel()), width - pad, y, Paint.Align.RIGHT)
    }

    private fun people(count: Int) = resources.getQuantityString(R.plurals.people, count, count)

    private fun cityName(id: Int) = resources.getStringArray(R.array.cities).let { it[id % it.size] }

    private fun unitName(kind: Kind): String = resources.getStringArray(R.array.units)[kind.ordinal]

    private fun tribeName(tribe: Int): String = resources.getStringArray(R.array.tribes)[tribe - 1]

    // === SECTION: Map ===

    /** The nearest scroll position that keeps the cursor away from the edge of the screen. */
    private fun scroll(at: Int, cursor: Int) =
        at.coerceIn(cursor - (SPAN - 1 - MARGIN), cursor - MARGIN).coerceIn(0, SIZE - SPAN)

    private fun drawMap(canvas: Canvas, bar: Float, pad: Float) {
        topRow = scroll(topRow, cursor / SIZE)
        leftCol = scroll(leftCol, cursor % SIZE)
        // Whole pixels, or the art gets uneven.
        val cell = floor(minOf(width.toFloat(), height - bar * 3) / SPAN)
        val left = floor((width - cell * SPAN) / 2)
        val top = round(bar)
        fun x(at: Int) = left + (at % SIZE - leftCol) * cell
        fun y(at: Int) = top + (at / SIZE - topRow) * cell
        fun visible(at: Int) = at / SIZE - topRow in 0 until SPAN && at % SIZE - leftCol in 0 until SPAN
        fun drawRoute(piece: Piece, target: Int) {
            for (at in game.route(piece, target)) if (visible(at)) drawDot(canvas, x(at), y(at), cell)
        }

        for (at in 0 until SIZE * SIZE) if (visible(at)) {
            drawArt(canvas, art.terrain(game.terrainAt(at), at), x(at), y(at), cell)
            if (game.terrainAt(at) == Terrain.WATER) drawCoast(canvas, at, x(at), y(at), cell)
            if (game.hasFind(at)) drawArt(canvas, art.chest, x(at), y(at), cell)
        }
        for (piece in game.myPieces.distinctBy { it.cell to it.target }) if (piece.target != -1) drawRoute(piece, piece.target)
        selected?.let { if (it.cell != cursor) drawRoute(it, cursor) }

        for (city in game.cities) if (visible(city.cell) && game.isSeen(city.cell)) drawCityIcon(canvas, city, x(city.cell), y(city.cell), cell)
        // The selected piece last, so it is on top of its stack, and boats over their passengers. Only the top one: the others would stick out.
        val badges = mutableMapOf<Piece, Int>()
        val onTop = compareBy<Piece>({ it === selected }, { it.kind.sails })
        val shown = shown()
        val moving = if (shown < 1) paths else emptyMap()
        for ((at, stack) in game.pieces.filter { it !in moving }.groupBy { it.cell }) if (visible(at) && game.isSeen(at)) {
            val piece = stack.maxWith(onTop)
            if (game.cityAt(at) != null) badges[piece] = stack.size
            else {
                drawPiece(canvas, piece, x(at), y(at), cell)
                if (stack.size > 1) drawCount(canvas, stack.size, x(at), y(at), cell)
            }
        }
        for ((path, group) in moving.keys.groupBy { moving.getValue(it) }) {
            val at = shown * (path.size - 1)
            val from = path[at.toInt()]
            val to = path[at.toInt() + 1]
            val part = at - at.toInt()
            if (visible(from) && visible(to)) drawPiece(canvas, group.maxWith(onTop), round(x(from) + (x(to) - x(from)) * part), round(y(from) + (y(to) - y(from)) * part), cell)
        }
        if (shown < 1) for (at in game.fights) if (visible(at) && game.isSeen(at)) drawArt(canvas, art.clash, x(at), y(at), cell)
        for ((color, stroke) in listOf(BACKGROUND to 4, HIGHLIGHT to 2)) {
            line.color = color
            line.strokeWidth = cell / TILE * stroke
            canvas.drawRect(x(cursor), y(cursor), x(cursor) + cell, y(cursor) + cell, line)
        }
        // Over the box, which would cover them.
        for ((piece, count) in badges) drawBadge(canvas, piece, count, x(piece.cell), y(piece.cell), cell)

        text.textSize = bar * 0.58f
        drawNews(canvas, height - bar * 2, bar, pad)
        // Covers the rest of a last row that doesn't quite fit.
        fill.color = BACKGROUND
        canvas.drawRect(0f, height - bar * 2, width.toFloat(), height.toFloat(), fill)
        text.color = Color.WHITE
        val info = height - bar * 1.5f
        drawText(canvas, describe(), pad, info, Paint.Align.LEFT)
        text.color = HIGHLIGHT
        drawText(canvas, context.getString(action().hint), width - pad, info, Paint.Align.RIGHT)
    }

    // === SECTION: World ===

    /** How much of the last moves to show, from 0 to 1. Asks for the next drawing until it is all. */
    private fun shown(): Float {
        if (paths.isEmpty() && game.fights.isEmpty()) return 1f
        val now = SystemClock.uptimeMillis()
        if (began == 0L) began = now
        val shown = (now - began) / SLIDE.toFloat()
        if (shown < 1) postInvalidateOnAnimation() else still()
        return minOf(1f, shown)
    }

    /** Everything known about the world: finds are purple, units dots and cities squares in their owner's color. */
    private fun drawOverview(canvas: Canvas, bar: Float, pad: Float) {
        val cell = minOf(width.toFloat(), height - bar * 3) / SIZE
        val left = (width - cell * SIZE) / 2
        fun x(at: Int) = left + (at % SIZE + 0.5f) * cell
        fun y(at: Int) = round(bar) + (at / SIZE + 0.5f) * cell
        fun square(at: Int, size: Float, color: Int) {
            fill.color = color
            canvas.drawRect(x(at) - cell * size / 2, y(at) - cell * size / 2, x(at) + cell * size / 2, y(at) + cell * size / 2, fill)
        }
        for (at in 0 until SIZE * SIZE) {
            square(at, 1f, when (game.terrainAt(at)) {
                Terrain.GRASS -> GRASS
                Terrain.FOREST -> OVERVIEW_FOREST
                Terrain.HILL -> HILL
                Terrain.WATER -> WATER
                null -> UNKNOWN
            })
            if (game.hasFind(at)) square(at, 0.8f, FIND)
        }
        for (piece in game.pieces) if (game.isSeen(piece.cell)) {
            fill.color = Color.BLACK
            canvas.drawCircle(x(piece.cell), y(piece.cell), cell * 0.75f, fill)
            fill.color = if (piece.owner == PLAYER) Color.WHITE else OWNERS[piece.owner]
            canvas.drawCircle(x(piece.cell), y(piece.cell), cell * 0.5f, fill)
        }
        for (city in game.cities) if (game.isSeen(city.cell)) {
            square(city.cell, 2.2f, Color.WHITE)
            square(city.cell, 1.5f, OWNERS[city.owner])
        }
        for ((color, stroke) in listOf(Color.BLACK to 0.9f, HIGHLIGHT to 0.45f)) {
            line.color = color
            line.strokeWidth = cell * stroke
            canvas.drawRect(x(cursor) - cell * 2, y(cursor) - cell * 2, x(cursor) + cell * 2, y(cursor) + cell * 2, line)
        }
        text.textSize = bar * 0.58f
        text.color = Color.WHITE
        val info = height - bar * 1.5f
        drawText(canvas, describe(), pad, info, Paint.Align.LEFT)
        text.color = HIGHLIGHT
        drawText(canvas, context.getString(R.string.ok_show), width - pad, info, Paint.Align.RIGHT)
    }

    // === SECTION: News and info line ===

    /** What just happened, over the bottom of the map until the next key. */
    private fun drawNews(canvas: Canvas, bottom: Float, bar: Float, pad: Float) {
        val lines = game.news.takeLast(4).map { tell(it) }
        val row = bar * 0.8f
        val top = bottom - lines.size * row
        fill.color = Color.BLACK
        canvas.drawRect(0f, top, width.toFloat(), bottom, fill)
        text.color = Color.WHITE
        lines.forEachIndexed { i, news -> drawText(canvas, news, pad, top + (i + 0.5f) * row, Paint.Align.LEFT) }
    }

    private fun tell(news: News): String {
        val city = if (news.city >= 0) cityName(news.city) else ""
        val tribe = if (news.tribe != PLAYER) tribeName(news.tribe) else ""
        return when (news.event) {
            Event.FOUND_FOOD -> context.getString(R.string.found_food, city)
            Event.FOUND_WORK -> context.getString(R.string.found_work, city)
            Event.FOUND_PERSON -> context.getString(R.string.found_person, city)
            Event.FOUND_WARRIOR -> context.getString(R.string.found_warrior)
            Event.FOUND_MAP -> context.getString(R.string.found_map)
            Event.LEARNED -> context.getString(R.string.learned, context.getString(techTexts(news.tech!!).first))
            Event.WE_HIT -> context.getString(R.string.we_hit, tribe)
            Event.WE_MISSED -> context.getString(R.string.we_missed)
            Event.WE_KILLED -> context.getString(R.string.we_killed, tribe)
            Event.WE_DIED -> context.getString(R.string.we_died)
            Event.WE_TOOK_CITY -> context.getString(R.string.we_took_city, city)
            Event.THEY_HIT -> context.getString(R.string.they_hit, tribe)
            Event.THEY_MISSED -> context.getString(R.string.they_missed, tribe)
            Event.THEY_KILLED -> context.getString(R.string.they_killed, tribe)
            Event.THEY_DIED -> context.getString(R.string.they_died, tribe)
            Event.WANT_PEACE -> context.getString(R.string.want_peace, tribe)
            Event.PEACE -> context.getString(R.string.peace_made, tribe)
            Event.REFUSED -> context.getString(R.string.peace_refused, tribe)
            Event.DECLARED_WAR -> context.getString(R.string.declared_war, tribe)
            Event.TRIBES_FIGHT -> context.getString(R.string.tribes_fight, tribe, tribeName(news.other))
            Event.TRIBE_TOOK_CITY -> context.getString(R.string.they_took_city, tribe, city)
            Event.THEY_TOOK_CITY -> context.getString(R.string.they_took_city, tribe, city)
            Event.HUNGRY -> context.getString(R.string.hungry)
            Event.WON_CITIES, Event.WON_TECHS -> context.getString(R.string.won)
            Event.LEADER -> context.getString(R.string.leader, tribe)
            Event.LEADER_GROWS -> context.getString(R.string.leader_grows, tribe, news.count, game.citiesToRule)
            Event.LEADER_WON -> context.getString(R.string.leader_won, tribe)
        }
    }

    private fun describe(): String {
        if (game.isLost) return context.getString(R.string.lost)
        selected?.takeIf { it.cell == cursor }?.let {
            val all = game.mates(it).size
            val everyone = game.company(it).size
            val many = resources.getStringArray(R.array.units_many)[it.kind.ordinal]
            if (woken.isNotEmpty() && nextGuards().isNotEmpty()) {
                return context.getString(R.string.next_guard, if (group.size > 1) "${group.size} $many" else unitName(it.kind))
            }
            if (group.size > all) return context.getString(R.string.everyone, group.size, if (all > 1) many else unitName(it.kind))
            val resting = if (it.kind.fights) game.resting(it) else 0
            if (resting > 0 && group.size == all) return context.getString(R.string.some_rest, all, all + resting, resting)
            if (group.size > 1) return context.getString(R.string.group, group.size, many)
            if (all > 1) return if (everyone > all) context.getString(R.string.one_of_mixed, all, everyone) else context.getString(R.string.one_of, all)
            // A settler has something more important to say.
            if (everyone > 1 && it.kind != Kind.SETTLER) return context.getString(R.string.one_mixed, unitName(it.kind), everyone)
        }
        if (selected != null && action() == Action.CITY) return context.getString(R.string.aim_unit)
        game.tribeAt(cursor)?.let {
            val who = listOfNotNull(tribeName(it), game.tribePieceAt(cursor)?.let { piece -> unitName(piece.kind) }).joinToString(" ")
            return context.getString(if (game.atWar(it)) R.string.tribe_war else R.string.tribe_peace, who)
        }
        if (selected == null && guards().isNotEmpty() && pieceToSelect()?.guard != false) {
            val asleep = game.aboard(cursor).count { it.guard }
            return if (asleep > 0) context.getString(R.string.aboard, asleep) else context.getString(R.string.guards, guards().size)
        }
        val piece = selected?.takeIf { it.cell == cursor } ?: pieceToSelect() ?: game.myPieces.firstOrNull { it.cell == cursor }
        if (piece != null) {
            if (piece.kind == Kind.SETTLER && piece === selected && piece.moves > 0 && !game.canFound(piece)) {
                return context.getString(R.string.too_close)
            }
            return context.getString(R.string.unit, unitName(piece.kind), piece.moves)
        }
        myCityAt(cursor)?.let { return cityName(it.id) }
        if (game.hasFind(cursor)) return context.getString(R.string.find)
        val land = game.terrainAt(cursor) ?: return context.getString(R.string.unknown)
        return context.getString(when (land) {
            Terrain.GRASS -> R.string.grass
            Terrain.FOREST -> R.string.forest
            Terrain.HILL -> R.string.hill
            Terrain.WATER -> R.string.water
        }, game.food(land, PLAYER), game.work(land, PLAYER))
    }

    // === SECTION: Tiles, cities and units ===

    private fun drawArt(canvas: Canvas, picture: Bitmap, x: Float, y: Float, cell: Float) {
        val pixel = cell / TILE
        place.set(x, y, x + picture.width * pixel, y + picture.height * pixel)
        canvas.drawBitmap(picture, null, place, sprite)
    }

    /** A rectangle in art pixels, from the top left corner of a cell. */
    private fun drawBox(canvas: Canvas, x: Float, y: Float, cell: Float, left: Int, top: Int, right: Int, bottom: Int, color: Int) {
        val pixel = cell / TILE
        fill.color = color
        canvas.drawRect(x + left * pixel, y + top * pixel, x + right * pixel, y + bottom * pixel, fill)
    }

    /** Beaches on a water cell, along every side and corner that touches land the player knows. */
    private fun drawCoast(canvas: Canvas, at: Int, x: Float, y: Float, cell: Float) {
        val land = (0 until 9).filter {
            val row = at / SIZE + it / 3 - 1
            val col = at % SIZE + it % 3 - 1
            row in 0 until SIZE && col in 0 until SIZE && game.terrainAt(row * SIZE + col).let { land -> land != null && land != Terrain.WATER }
        }
        for ((color, deep) in COAST) for (side in land) {
            val row = side / 3
            val col = side % 3
            drawBox(canvas, x, y, cell, if (col == 2) TILE - deep else 0, if (row == 2) TILE - deep else 0,
                if (col == 0) deep else TILE, if (row == 0) deep else TILE, color)
        }
    }

    private fun drawDot(canvas: Canvas, x: Float, y: Float, cell: Float) {
        drawBox(canvas, x, y, cell, 9, 9, 15, 15, BACKGROUND)
        drawBox(canvas, x, y, cell, 10, 10, 14, 14, Color.WHITE)
    }

    /** How many units share a cell. */
    private fun drawCount(canvas: Canvas, count: Int, x: Float, y: Float, cell: Float) {
        val wide = if (count > 9) 15 else 10
        drawBox(canvas, x, y, cell, TILE - wide, 0, TILE, 11, BACKGROUND)
        text.color = Color.WHITE
        text.textSize = cell * 0.44f
        drawText(canvas, count.toString(), x + cell * (TILE - wide / 2f) / TILE, y + cell * 0.23f, Paint.Align.CENTER)
    }

    /** Only drawn when hurt: one block per point left. */
    private fun drawHealth(canvas: Canvas, health: Int, x: Float, y: Float, cell: Float) {
        if (health == MAX_HEALTH) return
        drawBox(canvas, x, y, cell, 2, 20, 21, 25, BACKGROUND)
        for (i in 0 until MAX_HEALTH) drawBox(canvas, x, y, cell, 3 + i * 6, 21, 8 + i * 6, 24, if (i < health) HIGHLIGHT else EMPTY)
    }

    private fun drawCityIcon(canvas: Canvas, city: City, x: Float, y: Float, cell: Float) {
        if (game.atWar(city.owner)) drawArt(canvas, art.war, x, y, cell)
        drawArt(canvas, art.city(city.owner, Build.WALLS in city.buildings), x, y, cell)
        text.color = BACKGROUND
        text.textSize = cell * if (city.people > 9) 0.42f else 0.48f
        drawText(canvas, city.people.toString(), x + cell / 2, y + cell * 0.66f, Paint.Align.CENTER)
        drawHealth(canvas, city.health, x, y, cell)
    }

    /** People in their tribe's clothes. Yours are white, or gray without an order to give. */
    private fun drawPiece(canvas: Canvas, piece: Piece, x: Float, y: Float, cell: Float) {
        if (game.atWar(piece.owner)) drawArt(canvas, art.war, x, y, cell)
        drawArt(canvas, art.unit(piece), x, y, cell)
        if (piece.guard) drawArt(canvas, art.guard, x, y, cell)
        drawHealth(canvas, piece.health, x, y, cell)
    }

    /** A unit in a city: small and in the corner, so the number of people stays readable. */
    private fun drawBadge(canvas: Canvas, piece: Piece, count: Int, x: Float, y: Float, cell: Float) {
        val pixel = cell / TILE
        drawArt(canvas, art.badge(piece), x + 11 * pixel, y - 4 * pixel, cell)
        if (count > 1) {
            val wide = if (count > 9) 13 else 8
            drawBox(canvas, x, y, cell, 18, 9, 18 + wide, 19, BACKGROUND)
            text.color = Color.WHITE
            text.textSize = cell * 0.42f
            drawText(canvas, count.toString(), x + (18 + wide / 2f) * pixel, y + 13.5f * pixel, Paint.Align.CENTER)
        }
        if (piece.health == MAX_HEALTH) return
        drawBox(canvas, x, y, cell, 7, -4, 11, 9, BACKGROUND)
        for (i in 0 until MAX_HEALTH) drawBox(canvas, x, y, cell, 8, 5 - i * 4, 11, 8 - i * 4, if (i < piece.health) HIGHLIGHT else EMPTY)
    }

    // === SECTION: City and learning ===

    private class Choice(val name: Int, val about: Int, val turns: Int, val current: Boolean, val picture: Build?)

    private fun drawCity(canvas: Canvas, city: City, bar: Float, pad: Float) {
        val eaten = game.foodForArmy(city)
        val food = if (eaten > 0) context.getString(R.string.food_line_army, city.food, city.foodToGrow, game.foodPerTurn(city), eaten)
        else context.getString(R.string.food_line, city.food, city.foodToGrow, game.foodPerTurn(city))
        val work = context.getString(R.string.work_line, city.work, game.workPerTurn(city))
        drawChoices(canvas, food, work, R.string.choose, options(city).map { build ->
            val (name, about) = when (build) {
                null -> R.string.build_auto to R.string.about_auto
                Build.SCOUT -> R.string.build_scout to R.string.about_scout
                Build.WARRIOR -> R.string.build_warrior to R.string.about_warrior
                Build.SETTLER -> R.string.build_settler to R.string.about_settler
                Build.GRANARY -> R.string.build_granary to R.string.about_granary
                Build.WORKSHOP -> R.string.build_workshop to R.string.about_workshop
                Build.SPEARMAN -> R.string.build_spearman to R.string.about_spearman
                Build.ARCHER -> R.string.build_archer to R.string.about_archer
                Build.HORSEMAN -> R.string.build_horseman to R.string.about_horseman
                Build.SWORDSMAN -> R.string.build_swordsman to R.string.about_swordsman
                Build.CATAPULT -> R.string.build_catapult to R.string.about_catapult
                Build.BOAT -> R.string.build_boat to R.string.about_boat
                Build.WARSHIP -> R.string.build_warship to R.string.about_warship
                Build.LIBRARY -> R.string.build_library to R.string.about_library
                Build.WALLS -> R.string.build_walls to R.string.about_walls
                Build.GATHER -> R.string.build_gather to R.string.about_gather
                Build.MARKET -> R.string.build_market to R.string.about_market
                Build.HARBOR -> R.string.build_harbor to R.string.about_harbor
                Build.SCHOOL -> R.string.build_school to R.string.about_school
                Build.FORGE -> R.string.build_forge to R.string.about_forge
                Build.AQUEDUCT -> R.string.build_aqueduct to R.string.about_aqueduct
            }
            Choice(name, about, if (build == null || build == Build.GATHER) 0 else game.turnsToBuild(city, build), if (build == null) city.auto else !city.auto && build == city.building, build)
        }, bar, pad)
    }

    private fun techTexts(tech: Tech) = when (tech) {
        Tech.FARMING -> R.string.tech_farming to R.string.about_farming
        Tech.MINING -> R.string.tech_mining to R.string.about_mining
        Tech.BRONZE -> R.string.tech_bronze to R.string.about_bronze
        Tech.ARCHERY -> R.string.tech_archery to R.string.about_archery
        Tech.FORESTRY -> R.string.tech_forestry to R.string.about_forestry
        Tech.FISHING -> R.string.tech_fishing to R.string.about_fishing
        Tech.WRITING -> R.string.tech_writing to R.string.about_writing
        Tech.RIDING -> R.string.tech_riding to R.string.about_riding
        Tech.MASONRY -> R.string.tech_masonry to R.string.about_masonry
        Tech.IRON -> R.string.tech_iron to R.string.about_iron
        Tech.MEDICINE -> R.string.tech_medicine to R.string.about_medicine
        Tech.MATHEMATICS -> R.string.tech_mathematics to R.string.about_mathematics
        Tech.SAILING -> R.string.tech_sailing to R.string.about_sailing
        Tech.NAVIGATION -> R.string.tech_navigation to R.string.about_navigation
        Tech.TRADE -> R.string.tech_trade to R.string.about_trade
        Tech.ENGINEERING -> R.string.tech_engineering to R.string.about_engineering
        Tech.EDUCATION -> R.string.tech_education to R.string.about_education
        Tech.MACHINERY -> R.string.tech_machinery to R.string.about_machinery
    }

    private fun drawLearning(canvas: Canvas, bar: Float, pad: Float) {
        val points = context.getString(R.string.research_line, game.points, game.techCost, game.pointsPerTurn)
        drawChoices(canvas, points, context.getString(R.string.research_about), R.string.choose_tech, game.learnable.map { tech ->
            val (name, about) = techTexts(tech)
            Choice(name, about, game.turnsToLearn, tech == game.research, Build.entries.firstOrNull { it.needs == tech })
        }, bar, pad)
    }

    private fun drawChoices(canvas: Canvas, line1: String, line2: String, question: Int, choices: List<Choice>, bar: Float, pad: Float) {
        text.textSize = bar * 0.64f
        drawText(canvas, line1, pad, bar * 1.7f, Paint.Align.LEFT)
        drawText(canvas, line2, pad, bar * 2.6f, Paint.Align.LEFT)
        text.color = HIGHLIGHT
        drawText(canvas, context.getString(question), pad, bar * 3.8f, Paint.Align.LEFT)

        val row = bar * 1.75f
        val from = (choice - ROWS / 2).coerceIn(0, maxOf(0, choices.size - ROWS))
        // Scroll bar.
        if (choices.size > ROWS) {
            val step = ROWS * row / choices.size
            fill.color = Color.LTGRAY
            canvas.drawRect(width - pad * 0.7f, bar * 4.4f + from * step, width - pad * 0.2f, bar * 4.4f + (from + ROWS) * step, fill)
        }
        for (i in from until minOf(from + ROWS, choices.size)) {
            val item = choices[i]
            val top = bar * 4.4f + (i - from) * row
            fill.color = if (i == choice) HIGHLIGHT else UNKNOWN
            canvas.drawRect(pad, top, width - pad, top + row * 0.92f, fill)
            text.color = if (i == choice) Color.BLACK else Color.WHITE
            text.textSize = bar * 0.68f
            val name = context.getString(item.name)
            drawText(canvas, if (item.current) context.getString(R.string.current, name) else name, pad * 2, top + row * 0.27f, Paint.Align.LEFT)
            text.textSize = bar * 0.56f
            drawText(canvas, context.getString(item.about), pad * 2, top + row * 0.69f, Paint.Align.LEFT)
            if (item.turns > 0) {
                val turns = resources.getQuantityString(R.plurals.turns, item.turns, item.turns)
                drawText(canvas, turns, width - pad * 2, top + row * 0.27f, Paint.Align.RIGHT)
            }
            // Between the name and the longest number of turns.
            item.picture?.let { drawArt(canvas, art.build(it), round(width - pad * 2 - bar * 3.6f), round(top), floor(bar)) }
        }
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
