package io.github.djmcc34.calories

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val BACKGROUND = Color.parseColor("#101820")
private val SELECTED = Color.parseColor("#B9D7F2")
private val DIM = Color.parseColor("#A9B6C2")
private const val SAVE_KEY = "diary"
private const val MAX_DIGITS = 4
private const val VISIBLE_ROWS = 6

/** Draws today, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class DiaryView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("calories", Context.MODE_PRIVATE)
    private val diary = load()
    private var typed = ""
    private var selected = 0
    private var message: String? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private fun load(): Diary {
        val saved = prefs.getString(SAVE_KEY, null) ?: return Diary()
        return Diary.load(saved) ?: Diary().also {
            // Keep what can't be read, so the next save doesn't destroy it.
            prefs.edit().putString("unreadable", saved).apply()
        }
    }

    private fun save() {
        prefs.edit().putString(SAVE_KEY, diary.save()).apply()
        invalidate()
    }

    /** Asked for every time, so midnight and clock changes need no special handling. */
    private fun today() = LocalDate.now().toEpochDay()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        if (first) message = null
        val entries = diary.on(today())
        selected = selected.coerceIn(0, maxOf(0, entries.lastIndex))
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (entries.isNotEmpty()) selected = Math.floorMod(selected - 1, entries.size)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (entries.isNotEmpty()) selected = (selected + 1) % entries.size
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                val digit = keyCode - KeyEvent.KEYCODE_0
                if (first) type(digit) else if (event.repeatCount == 1) addFood(digit)
            }
            KeyEvent.KEYCODE_STAR -> typed = typed.dropLast(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (typed.isNotEmpty()) add(typed.toInt(), "") else entries.getOrNull(selected)?.let(::edit)
            }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU ->
                if (first) showMenu(entries.getOrNull(selected))
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    private fun type(digit: Int) {
        if (typed.length < MAX_DIGITS && (typed.isNotEmpty() || digit != 0)) typed += digit
    }

    /** Holding a key first types its digit, so only a lone digit turns into a saved food. */
    private fun addFood(digit: Int) {
        val food = diary.foods.getOrNull(digit - 1) ?: return
        if (typed != "$digit") return
        add(food.kcal, food.name)
        message = context.getString(R.string.added, food.name)
    }

    private fun add(kcal: Int, name: String) {
        diary.add(today(), kcal, name)
        typed = ""
        selected = 0
        save()
    }

    private fun nameOf(entry: Entry) = entry.name.ifEmpty { context.getString(R.string.unnamed) }

    private fun choose(title: String?, items: List<Pair<Int, () -> Unit>>) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setItems(items.map { context.getString(it.first) }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    private fun showMenu(entry: Entry?) = choose(null, buildList {
        add(R.string.saved_foods to ::showFoods)
        add(R.string.history to ::showHistory)
        add(R.string.goal to {
            ask(R.string.goal, if (diary.goal == 0) "" else "${diary.goal}", true) { diary.goal = it.toIntOrNull() ?: 0 }
        })
        if (entry != null) add(R.string.delete to { confirmDelete(entry) })
        add(R.string.help to ::showHelp)
    })

    private fun edit(entry: Entry) = choose("${nameOf(entry)}, ${entry.kcal}", listOf(
        R.string.change_name to { ask(R.string.name, entry.name, false) { entry.name = it } },
        R.string.change_calories to {
            ask(R.string.calories, "${entry.kcal}", true) { entry.kcal = it.toIntOrNull()?.takeIf { n -> n > 0 } ?: entry.kcal }
        },
        R.string.save_food to { saveFood(entry) },
        R.string.delete to { confirmDelete(entry) },
    ))

    private fun saveFood(entry: Entry) {
        if (diary.foods.size == MAX_FOODS) return tell(R.string.foods_full)
        fun keep() {
            diary.foods += Food(entry.kcal, entry.name)
            save()
        }
        if (entry.name.isNotEmpty()) return keep()
        // A food needs a name to be found again.
        ask(R.string.name, "", false) {
            entry.name = it
            if (it.isNotEmpty()) keep()
        }
    }

    private fun showFoods() {
        if (diary.foods.isEmpty()) return tell(R.string.no_foods)
        val rows = diary.foods.mapIndexed { i, food -> "${i + 1}  ${food.name}, ${food.kcal}" }
        AlertDialog.Builder(context).setTitle(R.string.foods_title).setItems(rows.toTypedArray()) { _, i ->
            val food = diary.foods[i]
            choose(food.name, listOf(
                R.string.add_today to { add(food.kcal, food.name) },
                R.string.delete_food to { confirmRemove(food) },
            ))
        }.show()
    }

    private fun dateName(day: Long) = LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("EEE d MMM"))

    private fun showHistory() {
        val days = diary.days()
        if (days.isEmpty()) return tell(R.string.no_history)
        val rows = days.map { "${dateName(it)}   ${diary.total(it)}" }
        AlertDialog.Builder(context).setTitle(R.string.history).setItems(rows.toTypedArray()) { _, i ->
            val entries = diary.on(days[i]).map { "${it.kcal}  ${nameOf(it)}" }
            AlertDialog.Builder(context).setTitle(rows[i]).setItems(entries.toTypedArray(), null).show()
        }.show()
    }

    private fun tell(message: Int) {
        AlertDialog.Builder(context).setMessage(message).setPositiveButton(R.string.ok, null).show()
    }

    private fun showHelp() {
        AlertDialog.Builder(context)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    private fun confirmRemove(food: Food) {
        AlertDialog.Builder(context)
            .setMessage(context.getString(R.string.confirm_remove, food.name))
            .setPositiveButton(R.string.yes) { _, _ ->
                diary.foods -= food
                save()
            }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun confirmDelete(entry: Entry) {
        AlertDialog.Builder(context)
            .setMessage(context.getString(R.string.confirm_delete, nameOf(entry), entry.kcal))
            .setPositiveButton(R.string.yes) { _, _ ->
                diary.delete(entry)
                save()
            }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun ask(title: Int, initial: String, number: Boolean, onDone: (String) -> Unit) {
        val input = EditText(context).apply {
            inputType = if (number) InputType.TYPE_CLASS_NUMBER
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(if (title == R.string.goal) 5 else if (number) MAX_DIGITS else 24))
            if (title == R.string.goal) setHint(R.string.goal_hint)
            setText(initial)
            setSelection(text.length)
            nextFocusDownId = android.R.id.button1 // OK rather than Cancel
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(R.string.ok) { _, _ ->
                onDone(input.text.toString().trim())
                save()
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        input.setOnEditorActionListener { _, _, _ -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick() }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val today = today()
        val entries = diary.on(today)
        val total = entries.sumOf { it.kcal }
        val pad = width * 0.03f

        text.color = DIM
        text.textSize = height * 0.05f
        drawText(canvas, dateName(today), width / 2f, height * 0.04f, Paint.Align.CENTER)
        // The same look whether under or over the goal.
        text.color = Color.WHITE
        text.textSize = height * 0.17f
        drawText(canvas, "$total", width / 2f, height * 0.155f, Paint.Align.CENTER)
        text.textSize = height * 0.055f
        val status = when {
            typed.isNotEmpty() -> null
            message != null -> message
            diary.goal > 0 -> context.getString(R.string.total_goal, diary.goal)
            else -> context.getString(R.string.calories)
        }
        if (status != null) {
            text.color = DIM
            drawText(canvas, status, width / 2f, height * 0.275f, Paint.Align.CENTER)
        } else {
            fill.color = SELECTED
            canvas.drawRect(width * 0.25f, height * 0.232f, width * 0.75f, height * 0.318f, fill)
            text.color = Color.BLACK
            text.textSize = height * 0.075f
            drawText(canvas, context.getString(R.string.adding, typed), width / 2f, height * 0.275f, Paint.Align.CENTER)
        }

        val top = height * 0.33f
        val row = height * 0.098f
        val current = selected.coerceIn(0, maxOf(0, entries.lastIndex))
        val firstRow = (current - VISIBLE_ROWS + 1).coerceAtLeast(0)
        if (entries.isEmpty()) {
            text.color = DIM
            text.textSize = row * 0.56f
            drawText(canvas, context.getString(R.string.empty), width / 2f, height * 0.55f, Paint.Align.CENTER)
        }
        entries.drop(firstRow).take(VISIBLE_ROWS).forEachIndexed { i, entry ->
            val y = top + (i + 0.5f) * row
            val focused = firstRow + i == current
            if (focused) {
                fill.color = SELECTED
                canvas.drawRect(0f, y - row / 2, width.toFloat(), y + row / 2, fill)
            }
            text.color = if (focused) Color.BLACK else Color.WHITE
            text.textSize = row * 0.62f
            val kcal = "${entry.kcal}"
            val room = width - pad * 3 - text.measureText(kcal)
            drawText(canvas, kcal, width - pad, y, Paint.Align.RIGHT)
            val name = TextUtils.ellipsize(nameOf(entry), text, room, TextUtils.TruncateAt.END).toString()
            drawText(canvas, name, pad, y, Paint.Align.LEFT)
        }

        text.color = Color.WHITE
        text.textSize = height * 0.05f
        val y = height * 0.96f
        drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
        if (typed.isNotEmpty()) {
            drawText(canvas, context.getString(R.string.save), width / 2f, y, Paint.Align.CENTER)
            drawText(canvas, context.getString(R.string.erase), width - pad, y, Paint.Align.RIGHT)
        } else if (entries.isNotEmpty()) {
            drawText(canvas, context.getString(R.string.edit), width - pad, y, Paint.Align.RIGHT)
        }
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
