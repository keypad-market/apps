package io.github.djmcc34.picker

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import kotlin.random.Random

private val BACKGROUND = Color.parseColor("#101820")
private val PANEL = Color.parseColor("#2C3A47")
private val SELECTED = Color.parseColor("#FFD600")
private val DIM = Color.parseColor("#A9B6C2")
private const val ANIMATION_MS = 450L
private const val FRAME_MS = 60L

private enum class Mode(val title: Int) {
    COIN(R.string.coin), DICE(R.string.dice), NUMBER(R.string.number), LIST(R.string.list)
}

/** Draws the screens, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class MainView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("picker", Context.MODE_PRIVATE)
    private val lists = loadLists()

    /** Null on the home screen. */
    private var mode: Mode? = null
    private var homeRow = 0

    private var diceCount = prefs.getInt("dice", 1).coerceIn(1, MAX_DICE)
    private var sides = prefs.getInt("sides", 6).takeIf { it in SIDES } ?: 6
    private val bounds = intArrayOf(prefs.getInt("from", 1), prefs.getInt("to", 100))
    private var bound = 0
    /** The next digit replaces the number instead of extending it. */
    private var freshBound = true
    private var listIndex = prefs.getInt("list", 0)
    private val list get() = lists.getOrNull(listIndex)

    /** The result per mode: a side, dice, a number or a name. Empty before the first pick. */
    private var result = emptyList<String>()
    private var animateUntil = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        listIndex = listIndex.coerceIn(0, maxOf(0, lists.lastIndex))
    }

    private fun loadLists(): ArrayList<PickList> {
        val saved = prefs.getString("lists", null) ?: return ArrayList()
        return load(saved) ?: ArrayList<PickList>().also {
            // Keep what can't be read, so the next save doesn't destroy it.
            prefs.edit().putString("unreadable", saved).apply()
        }
    }

    private fun changed() {
        prefs.edit()
            .putInt("dice", diceCount).putInt("sides", sides)
            .putInt("from", bounds[0]).putInt("to", bounds[1])
            .putInt("list", listIndex).putString("lists", save(lists))
            .apply()
        invalidate()
    }

    private fun open(to: Mode?) {
        mode = to
        result = emptyList()
        animateUntil = 0
        freshBound = true
        if (to != null) homeRow = to.ordinal
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        if (first && SystemClock.uptimeMillis() < animateUntil) {
            // Any key ends the animation and does nothing else, except leaving.
            animateUntil = 0
            invalidate()
            if (keyCode != KeyEvent.KEYCODE_BACK) return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            KeyEvent.KEYCODE_BACK -> if (mode == null) return super.onKeyDown(keyCode, event) else open(null)
            else -> if (!(if (mode == null) homeKey(keyCode) else modeKey(keyCode, first))) return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun homeKey(keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> homeRow = (homeRow + 3) % 4
            KeyEvent.KEYCODE_DPAD_DOWN -> homeRow = (homeRow + 1) % 4
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> open(Mode.entries[homeRow])
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_4 -> open(Mode.entries[keyCode - KeyEvent.KEYCODE_1])
            else -> return false
        }
        invalidate()
        return true
    }

    private fun modeKey(keyCode: Int, first: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> adjust(1)
            KeyEvent.KEYCODE_DPAD_DOWN -> adjust(-1)
            KeyEvent.KEYCODE_DPAD_LEFT -> turn(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> turn(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) pick()
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (mode == Mode.NUMBER) {
                val typed = (if (freshBound) 0 else bounds[bound]) * 10 + keyCode - KeyEvent.KEYCODE_0
                if (typed <= MAX_NUMBER) bounds[bound] = typed
                freshBound = false
                result = emptyList()
            }
            KeyEvent.KEYCODE_STAR -> if (mode == Mode.NUMBER) {
                bounds[bound] /= 10
                freshBound = false
                result = emptyList()
            }
            else -> return false
        }
        changed()
        return true
    }

    /** Up and down. */
    private fun adjust(by: Int) {
        when (mode) {
            Mode.DICE -> diceCount = (diceCount + by).coerceIn(1, MAX_DICE)
            Mode.NUMBER -> {
                bounds[bound] = (bounds[bound] + by).coerceIn(0, MAX_NUMBER)
                freshBound = true
            }
            Mode.LIST -> if (lists.isNotEmpty()) listIndex = Math.floorMod(listIndex - by, lists.size)
            else -> return
        }
        result = emptyList()
    }

    /** Left and right. */
    private fun turn(by: Int) {
        when (mode) {
            Mode.DICE -> sides = SIDES[Math.floorMod(SIDES.indexOf(sides) + by, SIDES.size)]
            Mode.NUMBER -> {
                bound = 1 - bound
                freshBound = true
                return
            }
            Mode.LIST -> list?.let { it.noRepeat = !it.noRepeat }
            else -> return
        }
        result = emptyList()
    }

    private fun pick() {
        result = when (mode) {
            Mode.COIN -> listOf(coinSide())
            Mode.DICE -> rollDice(diceCount, sides).map { "$it" }
            Mode.NUMBER -> listOf("${numberBetween(bounds[0], bounds[1])}")
            else -> {
                val list = list ?: return askNewList()
                if (list.choices.isEmpty()) return addChoices(list)
                if (list.noRepeat && list.left == 0) {
                    list.startOver()
                    emptyList()
                } else {
                    listOf(list.pick()!!)
                }
            }
        }
        if (result.isNotEmpty()) animateUntil = SystemClock.uptimeMillis() + ANIMATION_MS
    }

    private fun coinSide() = context.getString(if (Random.nextBoolean()) R.string.heads else R.string.tails)

    /** Something random to flash by before the result. */
    private fun decoy(): List<String> = when (mode) {
        Mode.COIN -> listOf(coinSide())
        Mode.DICE -> rollDice(diceCount, sides).map { "$it" }
        Mode.NUMBER -> listOf("${numberBetween(bounds[0], bounds[1])}")
        else -> listOf(list!!.choices.random().name)
    }

    private fun showMenu() {
        val list = list
        val actions = buildList<Pair<String, () -> Unit>> {
            if (list != null) {
                add(context.getString(R.string.add_to, list.name) to { addChoices(list) })
                if (list.choices.isNotEmpty()) add(context.getString(R.string.remove_from, list.name) to { removeChoice(list) })
                if (list.choices.any { it.picked }) add(context.getString(R.string.start_over) to {
                    list.startOver()
                    showList()
                })
                add(context.getString(R.string.rename, list.name) to {
                    ask(context.getString(R.string.list_name), list.name) { list.name = it }
                })
                add(context.getString(R.string.delete, list.name) to {
                    confirm(context.getString(R.string.confirm_delete, list.name)) {
                        lists.remove(list)
                        listIndex = 0
                    }
                })
            }
            add(context.getString(R.string.new_list) to ::askNewList)
            add(context.getString(R.string.help) to ::showHelp)
        }
        AlertDialog.Builder(context)
            .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
            .show()
    }

    /** Whatever was edited is what the player wants to see next. */
    private fun showList() {
        open(Mode.LIST)
        changed()
    }

    private fun askNewList() = ask(context.getString(R.string.list_name), "") {
        lists += PickList(it)
        listIndex = lists.lastIndex
        addChoices(lists.last())
    }

    /** Asks again after each one, until nothing is typed. */
    private fun addChoices(list: PickList) {
        val title = if (list.choices.isEmpty()) context.getString(R.string.first_choice)
        else context.getString(R.string.next_choice, list.choices.size)
        ask(title, "", again = { addChoices(list) }) { list.choices += Choice(it) }
    }

    private fun removeChoice(list: PickList) {
        AlertDialog.Builder(context)
            .setItems(list.choices.map { it.name }.toTypedArray()) { _, i ->
                confirm(context.getString(R.string.confirm_remove, list.choices[i].name)) { list.choices.removeAt(i) }
            }.show()
    }

    private fun showHelp() {
        AlertDialog.Builder(context)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    private fun confirm(message: String, action: () -> Unit) {
        AlertDialog.Builder(context)
            .setMessage(message)
            .setPositiveButton(R.string.yes) { _, _ ->
                action()
                showList()
            }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    /** With [again], OK asks for another one and the other button finishes, keeping what was typed. */
    private fun ask(title: String, initial: String, again: (() -> Unit)? = null, onDone: (String) -> Unit) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(40))
            setText(initial)
            setSelection(text.length)
            nextFocusDownId = android.R.id.button1 // OK rather than Done
        }
        fun accept(): Boolean {
            val typed = input.text.toString().trim()
            if (typed.isNotEmpty()) onDone(typed)
            showList()
            return typed.isNotEmpty()
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(R.string.ok) { _, _ ->
                if (accept()) again?.invoke()
            }
            .setNegativeButton(if (again == null) R.string.cancel else R.string.done) { _, _ ->
                if (again != null) accept()
            }
            .create()
        input.setOnEditorActionListener { _, _, _ -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
        // The center key too, unless the keyboard needs it first.
        input.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val bar = height * 0.09f
        val pad = width * 0.03f
        val mode = mode
        if (mode == null) {
            drawHome(canvas, height - bar)
        } else {
            text.color = Color.WHITE
            text.textSize = bar * 0.68f
            val left = list?.takeIf { mode == Mode.LIST && it.noRepeat }?.left
            val title = if (left == null) context.getString(mode.title) else context.getString(R.string.list_left, left)
            drawText(canvas, title, width / 2f, bar / 2, Paint.Align.CENTER)
            drawSettings(canvas, mode, bar, bar * 2.4f)
            val animating = SystemClock.uptimeMillis() < animateUntil
            drawResult(canvas, mode, if (animating) decoy() else result, bar * 2.6f, height - bar * 1.2f, animating)
            if (animating) postInvalidateDelayed(FRAME_MS)
        }
        text.color = Color.WHITE
        text.textSize = bar * 0.6f
        val y = height - bar / 2
        drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
        val action = when (mode) {
            null -> R.string.ok_open
            Mode.COIN -> R.string.ok_flip
            Mode.DICE -> R.string.ok_roll
            Mode.NUMBER -> R.string.ok_pick
            Mode.LIST -> list.let {
                if (it == null) R.string.ok_new_list
                else if (it.choices.isEmpty()) R.string.ok_add
                else if (it.noRepeat && it.left == 0) R.string.ok_start_over
                else R.string.ok_pick
            }
        }
        drawText(canvas, context.getString(action), width - pad, y, Paint.Align.RIGHT)
    }

    private fun drawHome(canvas: Canvas, bottom: Float) {
        val row = bottom / 4
        val pad = width * 0.04f
        for ((i, mode) in Mode.entries.withIndex()) {
            val focused = i == homeRow
            fill.color = if (focused) SELECTED else PANEL
            canvas.drawRect(pad / 2, i * row + pad / 2, width - pad / 2, (i + 1) * row - pad / 2, fill)
            text.color = if (focused) Color.BLACK else Color.WHITE
            text.textSize = row * 0.42f
            drawText(canvas, "${i + 1}", pad * 2, (i + 0.5f) * row, Paint.Align.LEFT)
            text.textSize = row * 0.36f
            drawText(canvas, context.getString(mode.title), width * 0.22f, (i + 0.5f) * row, Paint.Align.LEFT)
        }
    }

    /** Two boxes, one for each axis of the D-pad; arrows show which. */
    private fun drawSettings(canvas: Canvas, mode: Mode, top: Float, bottom: Float) {
        when (mode) {
            Mode.COIN -> Unit
            Mode.DICE -> {
                drawSetting(canvas, 0, "↕ " + resources.getQuantityString(R.plurals.dice_count, diceCount, diceCount), false, top, bottom)
                drawSetting(canvas, 1, "↔ d$sides", false, top, bottom)
            }
            Mode.NUMBER -> for (i in 0..1) {
                val label = context.getString(if (i == 0) R.string.from else R.string.to, bounds[i])
                drawSetting(canvas, i, label, i == bound, top, bottom)
            }
            Mode.LIST -> list?.let {
                drawSetting(canvas, 0, "↕ ${it.name}", false, top, bottom)
                val repeat = context.getString(if (it.noRepeat) R.string.no_repeat else R.string.repeats)
                drawSetting(canvas, 1, "↔ $repeat", false, top, bottom)
            }
        }
    }

    private fun drawSetting(canvas: Canvas, side: Int, s: String, focused: Boolean, top: Float, bottom: Float) {
        val gap = width * 0.015f
        val left = side * width / 2f + gap
        val right = left + width / 2f - gap * 2
        fill.color = if (focused) SELECTED else PANEL
        canvas.drawRect(left, top, right, bottom, fill)
        text.color = if (focused) Color.BLACK else Color.WHITE
        text.textSize = (bottom - top) * 0.44f
        val room = right - left - gap * 2
        text.textSize *= (room / text.measureText(s)).coerceIn(0.75f, 1f)
        val fitted = TextUtils.ellipsize(s, text, room, TextUtils.TruncateAt.END).toString()
        drawText(canvas, fitted, (left + right) / 2, (top + bottom) / 2, Paint.Align.CENTER)
    }

    private fun drawResult(canvas: Canvas, mode: Mode, shown: List<String>, top: Float, bottom: Float, animating: Boolean) {
        val middle = (top + bottom) / 2
        if (shown.isEmpty()) {
            val hint = when {
                mode != Mode.LIST -> context.getString(if (mode == Mode.NUMBER) R.string.number_hint else R.string.press_ok)
                list == null -> context.getString(R.string.no_lists)
                list!!.choices.isEmpty() -> context.getString(R.string.empty_list)
                list!!.noRepeat && list!!.left == 0 -> context.getString(R.string.all_picked)
                else -> resources.getQuantityString(R.plurals.choices, list!!.choices.size, list!!.choices.size)
            }
            return drawWrapped(canvas, hint, DIM, top, bottom, height * 0.07f)
        }
        val color = if (animating) DIM else Color.WHITE
        when (mode) {
            Mode.COIN -> {
                val r = (bottom - top) * 0.44f
                fill.color = if (animating) DIM else SELECTED
                canvas.drawCircle(width / 2f, middle, r, fill)
                line.color = Color.BLACK
                line.strokeWidth = r * 0.05f
                canvas.drawCircle(width / 2f, middle, r * 0.88f, line)
                text.color = Color.BLACK
                text.textSize = r * 0.5f
                drawText(canvas, shown[0], width / 2f, middle, Paint.Align.CENTER)
            }
            Mode.DICE -> drawDice(canvas, shown, color, top, bottom)
            else -> drawWrapped(canvas, shown[0], color, top, bottom, height * 0.22f)
        }
    }

    private fun drawDice(canvas: Canvas, shown: List<String>, color: Int, top: Float, bottom: Float) {
        val columns = if (shown.size <= 2) shown.size else if (shown.size == 4) 2 else 3
        val rows = (shown.size + columns - 1) / columns
        val totalRoom = if (shown.size > 1) (bottom - top) * 0.2f else 0f
        val cell = minOf(width.toFloat() / columns, (bottom - top - totalRoom) / rows)
        val x0 = (width - cell * columns) / 2
        val y0 = top + (bottom - top - totalRoom - cell * rows) / 2
        for ((i, value) in shown.withIndex()) {
            val x = x0 + i % columns * cell
            val y = y0 + i / columns * cell
            fill.color = color
            canvas.drawRoundRect(x + cell * 0.06f, y + cell * 0.06f, x + cell * 0.94f, y + cell * 0.94f, cell * 0.14f, cell * 0.14f, fill)
            text.color = Color.BLACK
            text.textSize = cell * 0.6f
            drawText(canvas, value, x + cell / 2, y + cell / 2, Paint.Align.CENTER)
        }
        if (shown.size > 1) {
            text.color = color
            text.textSize = totalRoom * 0.8f
            val total = context.getString(R.string.total, shown.sumOf { it.toInt() })
            drawText(canvas, total, width / 2f, bottom - totalRoom / 2, Paint.Align.CENTER)
        }
    }

    /** As big as fits, at most [size]. */
    private fun drawWrapped(canvas: Canvas, s: String, color: Int, top: Float, bottom: Float, size: Float) {
        text.color = color
        text.textAlign = Paint.Align.LEFT
        text.textSize = size
        val room = (width * 0.94f).toInt()
        fun layout() = StaticLayout.Builder.obtain(s, 0, s.length, text, room).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val longest = s.split(" ")
        while (text.textSize > size * 0.2f && (longest.any { text.measureText(it) > room } || layout().height > bottom - top)) {
            text.textSize *= 0.92f
        }
        val layout = layout()
        canvas.save()
        canvas.translate(width * 0.03f, (top + bottom - layout.height) / 2)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
