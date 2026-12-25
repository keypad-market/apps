package io.github.djmcc34.tally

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
private val SELECTED = Color.parseColor("#FFD600")
private val DONE = Color.parseColor("#6FD08C")
private val DIM = Color.parseColor("#A9B6C2")
private const val SAVE_KEY = "tallies"

/** Draws the list, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class TallyView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("tally", Context.MODE_PRIVATE)
    private val tallies = load()
    private val trackers get() = tallies.trackers
    private var selected = 0
    private var moving = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private fun load(): Tallies {
        val saved = prefs.getString(SAVE_KEY, null) ?: return Tallies()
        return Tallies.load(saved) ?: Tallies().also {
            // Keep what can't be read, so the next save doesn't destroy it.
            prefs.edit().putString("unreadable", saved).apply()
        }
    }

    private fun save() {
        prefs.edit().putString(SAVE_KEY, tallies.save()).apply()
        invalidate()
    }

    /** Asked for every time, so midnight and clock changes need no special handling. */
    private fun today() = LocalDate.now().toEpochDay()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> step(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> step(1)
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> if (first && !moving) {
                val index = keyCode - KeyEvent.KEYCODE_1
                if (index in trackers.indices) selected = index
                tallies.press(index, today())
            }
            KeyEvent.KEYCODE_STAR -> if (first && !moving) tallies.undo()?.let { selected = it }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (moving) moving = false else trackers.getOrNull(selected)?.let(::showHistory)
            }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) {
                if (moving) moving = false else showMenu()
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        save()
        return true
    }

    private fun step(by: Int) {
        if (trackers.isEmpty()) return
        val to = Math.floorMod(selected + by, trackers.size)
        if (moving) tallies.move(selected, to)
        selected = to
    }

    private fun showMenu() {
        val tracker = trackers.getOrNull(selected)
        val items = buildList {
            add(R.string.add)
            if (tracker != null) {
                add(R.string.rename)
                if (!tracker.habit) add(R.string.goal)
                add(R.string.reorder)
                add(R.string.delete)
            }
            add(R.string.help)
        }
        val names = items.map { context.getString(it) }.toTypedArray()
        val builder = AlertDialog.Builder(context)
        if (tracker != null) builder.setTitle(tracker.name)
        builder.setItems(names) { _, item ->
            when (items[item]) {
                R.string.add -> addTracker()
                R.string.rename -> ask(R.string.name, tracker!!.name, false) { if (it.isNotEmpty()) tracker.name = it }
                R.string.goal -> askGoal(tracker!!)
                R.string.reorder -> moving = true
                R.string.delete -> confirmDelete(tracker!!)
                R.string.help -> showHelp()
            }
            invalidate()
        }.show()
    }

    private fun showHelp() {
        AlertDialog.Builder(context)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    private fun addTracker() {
        if (trackers.size == MAX_TRACKERS) {
            AlertDialog.Builder(context).setMessage(R.string.full).setPositiveButton(R.string.ok, null).show()
            return
        }
        ask(R.string.name, "", false) { name ->
            if (name.isEmpty()) return@ask
            val kinds = arrayOf(context.getString(R.string.counter), context.getString(R.string.habit))
            AlertDialog.Builder(context).setTitle(name).setItems(kinds) { _, kind ->
                val tracker = Tracker(name, habit = kind == 1)
                tallies.add(tracker)
                selected = trackers.lastIndex
                save()
                if (!tracker.habit) askGoal(tracker)
            }.show()
        }
    }

    private fun askGoal(tracker: Tracker) {
        val goal = if (tracker.goal == 0) "" else tracker.goal.toString()
        ask(R.string.goal, goal, true) { tracker.changeGoal(it.toIntOrNull() ?: 0, today()) }
    }

    private fun confirmDelete(tracker: Tracker) {
        AlertDialog.Builder(context)
            .setMessage(context.getString(R.string.confirm_delete, tracker.name))
            .setPositiveButton(R.string.yes) { _, _ ->
                tallies.delete(trackers.indexOf(tracker))
                selected = minOf(selected, maxOf(0, trackers.lastIndex))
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
            filters = arrayOf(InputFilter.LengthFilter(if (number) 5 else 20))
            if (number) setHint(R.string.goal_hint)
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

    private fun showHistory(tracker: Tracker) {
        val today = today()
        val format = DateTimeFormatter.ofPattern("EEE d MMM")
        val first = minOf(today - 6, tracker.days.keys.minOrNull() ?: today)
        val rows = (today downTo first).map { day ->
            val value = if (tracker.habit) "" else "  ${tracker.count(day)}"
            LocalDate.ofEpochDay(day).format(format) + value + if (tracker.done(day)) "  ✓" else ""
        }
        AlertDialog.Builder(context)
            .setTitle(context.getString(R.string.history_title, tracker.name, tracker.streak(today), tracker.bestStreak()))
            .setItems(rows.toTypedArray(), null)
            .show()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val footer = height * 0.08f
        val row = (height - footer) / MAX_TRACKERS
        val today = today()
        if (trackers.isEmpty()) {
            text.color = Color.WHITE
            text.textSize = row * 0.6f
            drawText(canvas, context.getString(R.string.empty), width / 2f, height * 0.4f, Paint.Align.CENTER)
            text.color = DIM
            drawText(canvas, context.getString(R.string.empty_hint), width / 2f, height * 0.4f + row, Paint.Align.CENTER)
        }
        trackers.forEachIndexed { i, tracker -> drawRow(canvas, i, tracker, i * row, row, today) }

        text.color = Color.WHITE
        text.textSize = footer * 0.64f
        val y = height - footer / 2
        val pad = width * 0.03f
        if (moving) {
            drawText(canvas, context.getString(R.string.moving), pad, y, Paint.Align.LEFT)
            drawText(canvas, context.getString(R.string.done), width - pad, y, Paint.Align.RIGHT)
        } else {
            drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
            if (trackers.isNotEmpty()) drawText(canvas, context.getString(R.string.details), width / 2f, y, Paint.Align.CENTER)
            drawText(canvas, context.getString(R.string.undo), width - pad, y, Paint.Align.RIGHT)
        }
    }

    private fun drawRow(canvas: Canvas, i: Int, tracker: Tracker, top: Float, row: Float, today: Long) {
        val focused = i == selected
        if (focused) {
            fill.color = SELECTED
            canvas.drawRect(0f, top, width.toFloat(), top + row, fill)
        }
        val strong = if (focused) Color.BLACK else Color.WHITE
        val soft = if (focused) Color.BLACK else DIM
        val pad = width * 0.03f
        val left = width * 0.12f
        val upper = top + row * 0.32f
        val lower = top + row * 0.78f

        text.color = soft
        text.textSize = row * 0.6f
        drawText(canvas, "${i + 1}", pad, top + row / 2, Paint.Align.LEFT)

        val count = tracker.count(today)
        val value = when {
            tracker.habit -> if (count > 0) "✓" else "–"
            tracker.goal > 0 -> "$count/${tracker.goal}"
            else -> "$count"
        }
        text.color = strong
        text.textSize = row * 0.58f
        val valueWidth = text.measureText(value)
        drawText(canvas, value, width - pad, upper, Paint.Align.RIGHT)
        text.textSize = row * 0.5f
        val room = width - pad * 2 - valueWidth - left
        val name = TextUtils.ellipsize(tracker.name, text, room, TextUtils.TruncateAt.END).toString()
        drawText(canvas, name, left, upper, Paint.Align.LEFT)

        // The last 7 days, today on the right: filled is done, a dot is started, an outline is nothing.
        val box = row * 0.28f
        for (d in 0..6) {
            val day = today - 6 + d
            val x = left + d * box * 1.6f
            fill.color = if (focused) Color.BLACK else DONE
            line.color = soft
            line.strokeWidth = maxOf(1f, row * 0.03f)
            if (tracker.done(day)) {
                canvas.drawRect(x, lower - box / 2, x + box, lower + box / 2, fill)
            } else {
                canvas.drawRect(x, lower - box / 2, x + box, lower + box / 2, line)
                if (tracker.count(day) > 0) canvas.drawCircle(x + box / 2, lower, box * 0.22f, fill)
            }
        }
        text.color = soft
        text.textSize = row * 0.38f
        val streak = tracker.streak(today)
        if (streak > 0) drawText(canvas, context.getString(R.string.streak, streak), width - pad, lower, Paint.Align.RIGHT)
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
