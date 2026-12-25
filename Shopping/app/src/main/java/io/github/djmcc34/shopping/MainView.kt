package io.github.djmcc34.shopping

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView

private val BACKGROUND = Color.parseColor("#101820")
private val HEADER = Color.parseColor("#2C3A47")
private val SELECTED = Color.parseColor("#FFD600")
private val DIM = Color.parseColor("#A9B6C2")
private const val SAVE_KEY = "lists"
private const val SUGGESTIONS = 2

/** Draws the list, handles keys, and saves to preferences. All sizes derive from the view's pixels. */
class MainView(context: Context) : View(context) {
    private val prefs = context.getSharedPreferences("shopping", Context.MODE_PRIVATE)
    private val lists = load()
    private val list get() = lists.list
    private var selected = 0
    private var moving = false
    /** How far the rows are scrolled, in pixels. */
    private var scroll = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private fun load(): Lists {
        val saved = prefs.getString(SAVE_KEY, null)
        saved?.let(Lists::load)?.let { return it }
        // Keep what can't be read, so the next save doesn't destroy it.
        if (saved != null) prefs.edit().putString("unreadable", saved).apply()
        return Lists(arrayListOf(R.string.groceries, R.string.hardware).mapTo(ArrayList()) { ShoppingList(context.getString(it)) })
    }

    private fun changed() {
        selected = selected.coerceIn(0, maxOf(0, list.items.lastIndex))
        prefs.edit().putString(SAVE_KEY, lists.save()).apply()
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        val filled = list.items.isNotEmpty()
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> step(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> step(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (filled && !moving) list.changeQuantity(selected, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (filled && !moving) list.changeQuantity(selected, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) {
                if (moving) moving = false else if (filled) list.toggle(selected) else addItems()
            }
            KeyEvent.KEYCODE_STAR -> if (first && filled) moving = !moving
            KeyEvent.KEYCODE_POUND -> if (first && !moving) addItems()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) {
                if (moving) moving = false else showMenu()
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        changed()
        return true
    }

    private fun step(by: Int) {
        if (list.items.isEmpty()) return
        selected = if (moving) list.move(selected, by) else Math.floorMod(selected + by, list.items.size)
    }

    private fun showMenu() {
        val item = list.items.getOrNull(selected)
        val actions = buildList<Pair<Int, () -> Unit>> {
            add(R.string.add to ::addItems)
            if (item != null) {
                add(R.string.edit to { editItem() })
                add(R.string.delete to {
                    confirm(context.getString(R.string.confirm_delete, item.name)) { list.items.remove(item) }
                })
                val regular = if (list.isRegular(item.name)) R.string.forget_regular else R.string.save_regular
                add(regular to {
                    list.toggleRegular(item.name)
                    changed()
                })
            }
            add(R.string.regulars to ::showRegulars)
            val checked = list.items.count { it.checked }
            if (checked > 0) add(R.string.clear_checked to {
                confirm(resources.getQuantityString(R.plurals.confirm_clear, checked, checked)) { list.clearChecked() }
            })
            add(R.string.lists to ::showLists)
            add(R.string.help to ::showHelp)
        }
        choose(item?.name, actions)
    }

    private fun choose(title: String?, actions: List<Pair<Int, () -> Unit>>) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setItems(actions.map { context.getString(it.first) }.toTypedArray()) { _, i -> actions[i].second() }
            .show()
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
                changed()
            }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    /** Checks the regulars that should be on the list; the others are left alone. */
    private fun showRegulars() {
        val names = list.regulars.toTypedArray()
        if (names.isEmpty()) {
            AlertDialog.Builder(context).setMessage(R.string.no_regulars).setPositiveButton(R.string.ok, null).show()
            return
        }
        val chosen = BooleanArray(names.size)
        AlertDialog.Builder(context)
            .setTitle(R.string.regulars_title)
            .setMultiChoiceItems(names, chosen) { _, i, on -> chosen[i] = on }
            .setPositiveButton(R.string.add) { _, _ ->
                names.filterIndexed { i, _ -> chosen[i] }.forEach { selected = list.add(it) }
                changed()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showLists() {
        val names = lists.all.map { l -> "${l.name} (${l.items.count { !it.checked }})" }
        val extra = buildList {
            add(R.string.new_list)
            add(R.string.rename_list)
            if (lists.all.size > 1) add(R.string.delete_list)
        }
        AlertDialog.Builder(context)
            .setSingleChoiceItems((names + extra.map { context.getString(it) }).toTypedArray(), lists.current) { dialog, i ->
                dialog.dismiss()
                if (i < names.size) return@setSingleChoiceItems open { lists.current = i }
                when (extra[i - names.size]) {
                    R.string.new_list -> ask(R.string.new_list, "") { name -> open { lists.add(name) } }
                    R.string.rename_list -> ask(R.string.rename_list, list.name) { list.name = it }
                    R.string.delete_list -> confirm(context.getString(R.string.confirm_delete_list, list.name)) {
                        open { lists.deleteCurrent() }
                    }
                }
            }.show()
    }

    private fun open(change: () -> Unit) {
        change()
        selected = 0
        changed()
    }

    private fun editItem() = ask(R.string.edit, list.items[selected].name) { list.rename(selected, it) }

    /** Stays open after each item, so several can be typed in a row. */
    private fun addItems() = ask(R.string.add, "", keepOpen = true) { selected = list.add(it) }

    private fun ask(title: Int, initial: String, keepOpen: Boolean = false, onDone: (String) -> Unit) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(60))
            setText(initial)
            setSelection(text.length)
            nextFocusDownId = android.R.id.button1 // OK rather than Cancel
        }
        val suggestions = ArrayAdapter<String>(context, android.R.layout.simple_list_item_1)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(input)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(content)
            .setPositiveButton(if (keepOpen) R.string.add else R.string.ok, null)
            .setNegativeButton(if (keepOpen) R.string.done else R.string.cancel, null)
            .create()

        fun done(typed: String) {
            val name = typed.trim()
            if (name.isEmpty()) return dialog.dismiss()
            onDone(name)
            changed()
            if (!keepOpen) return dialog.dismiss()
            dialog.setTitle(context.getString(R.string.added, name))
            input.setText("")
            input.requestFocus()
        }
        if (keepOpen) {
            val choices = ListView(context).apply {
                id = android.R.id.list
                adapter = suggestions
                setOnItemClickListener { _, _, i, _ -> done(suggestions.getItem(i)!!) }
            }
            content.addView(choices)
            input.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable) {
                    suggestions.clear()
                    suggestions.addAll(list.suggest(s.toString(), SUGGESTIONS))
                    input.nextFocusDownId = if (suggestions.isEmpty) android.R.id.button1 else choices.id
                }
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
            })
        }
        input.setOnEditorActionListener { _, _, event ->
            // An Enter key arrives here twice, going down and up.
            if (event == null || event.action == KeyEvent.ACTION_DOWN) done(input.text.toString())
            true
        }
        // The center key too, unless the keyboard needs it first.
        input.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) done(input.text.toString())
            true
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { done(input.text.toString()) }
        // Done keeps what is still in the field.
        if (keepOpen) dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            done(input.text.toString())
            dialog.dismiss()
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val bar = height * 0.08f
        val pad = width * 0.03f
        if (list.items.isEmpty()) {
            text.color = Color.WHITE
            text.textSize = height * 0.065f
            drawText(canvas, context.getString(R.string.empty), width / 2f, height * 0.42f, Paint.Align.CENTER)
            text.color = DIM
            text.textSize = height * 0.055f
            drawText(canvas, context.getString(R.string.empty_hint), width / 2f, height * 0.52f, Paint.Align.CENTER)
        } else {
            drawItems(canvas, bar, height - bar)
        }

        fill.color = HEADER
        canvas.drawRect(0f, 0f, width.toFloat(), bar, fill)
        text.color = Color.WHITE
        text.textSize = bar * 0.68f
        val left = context.getString(R.string.left, list.items.count { !it.checked })
        drawText(canvas, left, width - pad, bar / 2, Paint.Align.RIGHT)
        val room = width - pad * 3 - text.measureText(left)
        val name = TextUtils.ellipsize(list.name, text, room, TextUtils.TruncateAt.END).toString()
        drawText(canvas, name, pad, bar / 2, Paint.Align.LEFT)

        fill.color = BACKGROUND
        canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), fill)
        val y = height - bar / 2
        if (moving) {
            drawText(canvas, context.getString(R.string.moving), pad, y, Paint.Align.LEFT)
            drawText(canvas, context.getString(R.string.drop), width - pad, y, Paint.Align.RIGHT)
        } else {
            drawText(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
            if (list.items.isNotEmpty()) drawText(canvas, context.getString(R.string.move), width / 2f, y, Paint.Align.CENTER)
            drawText(canvas, context.getString(R.string.hash_add), width - pad, y, Paint.Align.RIGHT)
        }
    }

    /** Rows are as tall as their wrapped names. */
    private fun drawItems(canvas: Canvas, top: Float, bottom: Float) {
        val pad = width * 0.03f
        val size = height * 0.07f
        text.textSize = size
        text.textAlign = Paint.Align.LEFT
        val nameLeft = pad * 2 + size
        val quantityRoom = text.measureText("×$MAX_QUANTITY")
        val names = list.items.map {
            val room = width - nameLeft - pad - if (it.quantity > 0) quantityRoom + pad else 0f
            StaticLayout.Builder.obtain(it.name, 0, it.name.length, text, room.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        }
        val gap = size * 0.32f
        val tops = names.runningFold(0f) { y, name -> y + name.height + gap * 2 }
        // Scroll just enough to show the whole selected row.
        scroll = scroll.coerceIn(tops[selected + 1] - (bottom - top), tops[selected])
            .coerceIn(0f, maxOf(0f, tops.last() - (bottom - top)))

        list.items.forEachIndexed { i, item ->
            val y = top + tops[i] - scroll
            val rowBottom = top + tops[i + 1] - scroll
            if (rowBottom < top || y > bottom) return@forEachIndexed
            val focused = i == selected
            if (focused) {
                fill.color = SELECTED
                canvas.drawRect(0f, y, width.toFloat(), rowBottom, fill)
            }
            val color = if (focused) Color.BLACK else if (item.checked) DIM else Color.WHITE
            val middle = y + gap + names[i].getLineBottom(0) / 2f
            drawCheckBox(canvas, item.checked, pad, middle - size * 0.42f, size * 0.84f, color)
            text.color = color
            text.isStrikeThruText = item.checked
            canvas.save()
            canvas.translate(nameLeft, y + gap)
            names[i].draw(canvas)
            canvas.restore()
            text.isStrikeThruText = false
            if (item.quantity > 0) drawText(canvas, "×${item.quantity}", width - pad, middle, Paint.Align.RIGHT)
            text.textAlign = Paint.Align.LEFT
            if (focused && moving) {
                line.color = Color.WHITE
                line.strokeWidth = pad
                canvas.drawRect(pad / 2, y + pad / 2, width - pad / 2, rowBottom - pad / 2, line)
            }
        }
    }

    private fun drawCheckBox(canvas: Canvas, checked: Boolean, x: Float, y: Float, size: Float, color: Int) {
        line.color = color
        line.strokeWidth = size * 0.12f
        canvas.drawRect(x, y, x + size, y + size, line)
        if (checked) {
            canvas.drawLine(x + size * 0.2f, y + size * 0.5f, x + size * 0.45f, y + size * 0.75f, line)
            canvas.drawLine(x + size * 0.42f, y + size * 0.75f, x + size * 0.82f, y + size * 0.25f, line)
        }
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
