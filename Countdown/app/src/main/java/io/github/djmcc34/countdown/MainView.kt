package io.github.djmcc34.countdown

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextPaint
import android.text.TextUtils
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val BACKGROUND = Color.parseColor("#101820")
private val PANEL = Color.parseColor("#2C3A47")
private val SELECTED = Color.parseColor("#FFD600")
private val DIM = Color.parseColor("#A9B6C2")
private val DATE = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
private const val SAVE_KEY = "events"
private const val ROWS = 5

/** Draws the list, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class MainView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("countdown", Context.MODE_PRIVATE)
    private var events = load()
    private var selected: Event? = null
    private var firstRow = 0

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private fun load(): List<Event> {
        val saved = prefs.getString(SAVE_KEY, null) ?: return emptyList()
        return load(saved) ?: emptyList<Event>().also {
            // Keep what can't be read, so the next save doesn't destroy it.
            prefs.edit().putString("unreadable", saved).apply()
        }
    }

    /** Asked for every time, so midnight and clock changes need no special handling. */
    private fun today() = LocalDate.now()

    /** Puts [new] in the place of [old]; either may be null. */
    private fun replace(old: Event?, new: Event?) {
        events = events.filter { it !== old } + listOfNotNull(new)
        prefs.edit().putString(SAVE_KEY, save(events)).apply()
        selected = new
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> step(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> step(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                if (first) current()?.let(::showEvent) ?: addEvent()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun current() = selected ?: sorted(events, today()).firstOrNull()

    private fun step(by: Int) {
        val list = sorted(events, today())
        if (list.isEmpty()) return
        selected = list[Math.floorMod(list.indexOfFirst { it === current() } + by, list.size)]
        invalidate()
    }

    private fun showMenu() {
        val event = current()
        val items = if (event == null) listOf(R.string.add, R.string.help)
        else listOf(R.string.add, R.string.edit, R.string.delete, R.string.help)
        AlertDialog.Builder(context)
            .setTitle(event?.name)
            .setItems(items.map { context.getString(it) }.toTypedArray()) { _, item ->
                when (items[item]) {
                    R.string.add -> addEvent()
                    R.string.edit -> askEvent(event)
                    R.string.delete -> confirmDelete(event!!)
                    R.string.help -> showText(null, context.getString(R.string.help_text))
                }
            }.show()
    }

    private fun addEvent() = askEvent(null)

    /** Name, then date, then repeat. Nothing changes until the last step. */
    private fun askEvent(old: Event?) = askName(old?.name.orEmpty()) { name ->
        askDate(name, old?.date) { date ->
            val kinds = arrayOf(context.getString(R.string.once), context.getString(R.string.yearly))
            AlertDialog.Builder(context)
                .setTitle(date.format(DATE))
                .setSingleChoiceItems(kinds, if (old?.yearly == true) 1 else 0) { dialog, kind ->
                    dialog.dismiss()
                    replace(old, Event(name, date, kind == 1))
                }.show()
        }
    }

    private fun askName(initial: String, onDone: (String) -> Unit) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(40))
            setText(initial)
        }
        ask(R.string.name, input) {
            val name = input.text.toString().trim()
            if (name.isNotEmpty()) onDone(name)
            name.isNotEmpty()
        }
    }

    private fun askDate(name: String, initial: LocalDate?, onDone: (LocalDate) -> Unit) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(8))
            setHint(R.string.date_hint)
            setText(initial?.let(::digits).orEmpty())
        }
        val dialog = ask(R.string.date, input) {
            val date = parseDate(input.text.toString())
            if (date != null) onDone(date)
            date != null
        }
        fun describe() {
            val typed = input.text.toString()
            dialog.setTitle(
                parseDate(typed)?.format(DATE)
                    ?: if (typed.length == 8) context.getString(R.string.bad_date) else context.getString(R.string.date_for, name),
            )
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable) = describe()
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
        })
        describe()
    }

    /** Stays open until [onOk] accepts the input. */
    private fun ask(title: Int, input: EditText, onOk: () -> Boolean): AlertDialog {
        input.setSelection(input.text.length)
        input.nextFocusDownId = android.R.id.button1 // OK rather than Cancel
        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        fun done() {
            if (onOk()) dialog.dismiss()
        }
        input.setOnEditorActionListener { _, _, event ->
            // An Enter key arrives here twice, going down and up.
            if (event == null || event.action == KeyEvent.ACTION_DOWN) done()
            true
        }
        // The center key too, unless the keyboard needs it first.
        input.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) done()
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { done() }
        return dialog
    }

    private fun showEvent(event: Event) {
        val today = today()
        val lines = listOfNotNull(
            event.next(today).format(DATE),
            label(event.days(today)),
            if (event.yearly) context.getString(R.string.yearly_since, event.date.format(DATE)) else null,
        )
        showText(event.name, lines.joinToString("\n"))
    }

    private fun showText(title: String?, message: String) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    private fun confirmDelete(event: Event) {
        AlertDialog.Builder(context)
            .setMessage(context.getString(R.string.confirm_delete, event.name))
            .setPositiveButton(R.string.yes) { _, _ -> replace(event, null) }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun label(days: Long) = when {
        days == 0L -> context.getString(R.string.today)
        days > 0 -> resources.getQuantityString(R.plurals.days_left, days.toInt(), days)
        else -> resources.getQuantityString(R.plurals.days_since, -days.toInt(), -days)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val today = today()
        val list = sorted(events, today)
        val footer = height * 0.08f
        val pad = width * 0.03f
        if (list.isEmpty()) {
            text.color = Color.WHITE
            text.textSize = height * 0.07f
            drawText(canvas, context.getString(R.string.empty), width / 2f, height * 0.42f, Paint.Align.CENTER)
            text.color = DIM
            text.textSize = height * 0.055f
            drawText(canvas, context.getString(R.string.empty_hint), width / 2f, height * 0.52f, Paint.Align.CENTER)
        } else {
            val panel = height * 0.32f
            drawNext(canvas, list.first(), today, panel)
            val at = list.indexOfFirst { it === current() }
            firstRow = firstRow.coerceIn(maxOf(0, at - ROWS + 1), at).coerceAtMost(maxOf(0, list.size - ROWS))
            val row = (height - footer - panel) / ROWS
            for (i in firstRow until minOf(list.size, firstRow + ROWS)) {
                drawRow(canvas, list[i], i == at, panel + (i - firstRow) * row, row, today)
            }
        }
        text.color = Color.WHITE
        text.textSize = footer * 0.64f
        val y = height - footer / 2
        drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
        val key = if (list.isEmpty()) R.string.ok_add else R.string.ok_open
        drawText(canvas, context.getString(key), width / 2f, y, Paint.Align.CENTER)
        if (list.size > ROWS) {
            val at = list.indexOfFirst { it === current() } + 1
            drawText(canvas, "$at/${list.size}", width - pad, y, Paint.Align.RIGHT)
        }
    }

    /** The first event is the next one, or the latest if all have passed. */
    private fun drawNext(canvas: Canvas, event: Event, today: LocalDate, height: Float) {
        fill.color = PANEL
        canvas.drawRect(0f, 0f, width.toFloat(), height * 0.97f, fill)
        val days = event.days(today)
        text.color = Color.WHITE
        text.textSize = height * 0.2f
        drawText(canvas, ellipsize(event.name, width * 0.94f), width / 2f, height * 0.14f, Paint.Align.CENTER)
        val label = label(days)
        text.color = SELECTED
        if (days == 0L) {
            text.textSize = height * 0.42f
            drawText(canvas, label, width / 2f, height * 0.55f, Paint.Align.CENTER)
        } else {
            text.textSize = height * 0.5f
            val number = Math.abs(days).toString()
            drawText(canvas, number, width / 2f, height * 0.49f, Paint.Align.CENTER)
            text.color = Color.WHITE
            text.textSize = height * 0.18f
            drawText(canvas, label.removePrefix(number).trim(), width / 2f, height * 0.84f, Paint.Align.CENTER)
        }
    }

    private fun drawRow(canvas: Canvas, event: Event, focused: Boolean, top: Float, row: Float, today: LocalDate) {
        if (focused) {
            fill.color = SELECTED
            canvas.drawRect(0f, top, width.toFloat(), top + row, fill)
        }
        val pad = width * 0.03f
        text.color = if (focused) Color.BLACK else Color.WHITE
        text.textSize = row * 0.42f
        drawText(canvas, ellipsize(event.name, width - pad * 2), pad, top + row * 0.3f, Paint.Align.LEFT)
        text.color = if (focused) Color.BLACK else DIM
        text.textSize = row * 0.36f
        val date = event.next(today).format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
        drawText(canvas, if (event.yearly) "↻ $date" else date, pad, top + row * 0.74f, Paint.Align.LEFT)
        drawText(canvas, label(event.days(today)), width - pad, top + row * 0.74f, Paint.Align.RIGHT)
    }

    private fun ellipsize(s: String, room: Float) = TextUtils.ellipsize(s, text, room, TextUtils.TruncateAt.END).toString()

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
