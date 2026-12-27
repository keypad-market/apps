package io.github.djmcc34.shared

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
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Something to open. [note] is shown behind it in gray, or below it. [number] is for the app. */
class Result(val name: String, val note: String = "", val number: Int = 0)

class SearchTexts(val hint: String, val menu: String, val open: String, val list: String)

/** The box to type in and what was found below it. With [tall], a result has a second line for its note. */
class SearchView(context: Context, private val texts: SearchTexts, private val tall: Boolean, private val keys: Keys) : LinearLayout(context) {
    interface Keys {
        fun typed(text: String)
        fun open(result: Result)
        fun menu()
        fun leave()
    }

    private var backDown = false
    private val ok = TextView(context)

    val field = EditText(context)
    val rows = Rows()

    init {
        orientation = VERTICAL
        setBackgroundColor(BACKGROUND)
        field.apply {
            look(this, 20f, Color.WHITE)
            setHintTextColor(DIM)
            hint = texts.hint
            setBackgroundColor(HEADER)
            setPadding(px(8f), px(5f), px(8f), px(5f))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(InputFilter.LengthFilter(60))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) = keys.typed(s.toString())
            })
            // The first OK takes the word from the keyboard; the next one comes here, as a key or as an action.
            setOnKeyListener { _, keyCode, event ->
                val down = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (down) rows.openFirst()
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (down && rows.results.isNotEmpty()) rows.enter()
                    KeyEvent.KEYCODE_DPAD_UP -> Unit // would jump to the front of the text
                    else -> return@setOnKeyListener false
                }
                true
            }
            setOnEditorActionListener { _, _, event ->
                if (event == null) rows.openFirst()
                true
            }
            setOnFocusChangeListener { _, _ -> showHint() }
        }
        addView(field, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(rows, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(LinearLayout(context).apply {
            setBackgroundColor(HEADER)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(7f), 0, px(7f), 0)
            addView(TextView(context).also { look(it, 15f, Color.WHITE); it.text = texts.menu }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            look(ok, 15f, Color.WHITE)
            addView(ok)
        }, LayoutParams(LayoutParams.MATCH_PARENT, px(25.6f)))
        setOnApplyWindowInsetsListener { _, insets ->
            // The keyboard lies just above the bottom bar, and draws 8 pixels more than it says.
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            rows.covered = if (keyboard == 0) 0 else maxOf(0, keyboard + px(10f) - px(25.6f))
            insets
        }
    }

    private fun px(size: Float) = (size * resources.displayMetrics.heightPixels / 320f + 0.5f).toInt()

    private fun look(view: TextView, size: Float, color: Int) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
        view.setTextColor(color)
    }

    fun showHint() {
        ok.text = if (rows.results.isEmpty()) "" else if (rows.isFocused || field.text.isNotBlank()) texts.open else texts.list
    }

    fun type() {
        field.requestFocus()
        field.post { if (isShown) context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (down && event.repeatCount == 0) keys.menu()
            // The keyboard erases with Back. Holding it until the box is empty must not close the app too.
            KeyEvent.KEYCODE_BACK -> if (down && event.repeatCount == 0) backDown = true else if (!down) {
                if (backDown && !event.isCanceled) {
                    if (rows.isFocused) type() else if (field.text.isNotEmpty()) field.setText("") else keys.leave()
                }
                backDown = false
            }
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }

    inner class Rows : View(context) {
        var results = emptyList<Result>()
            private set
        private var heading = ""
        var selected = 0
        private var first = 0
        var covered = 0 // by the keyboard
            set(value) {
                field = value
                invalidate()
            }
        private val fill = Paint()
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val line = px(25f)
        private val row = px(if (tall) 38f else 25f)
        private val shown get() = maxOf(1, (height - covered - (if (heading.isEmpty()) 0 else line)) / row)

        init {
            isFocusable = true
            defaultFocusHighlightEnabled = false
        }

        fun show(newHeading: String, newResults: List<Result>) {
            heading = newHeading
            results = newResults
            selected = 0
            first = 0
            showHint()
            invalidate()
        }

        fun enter() {
            requestFocus()
            context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
            invalidate()
        }

        /** From the box, OK opens the first result, but only of what was typed. */
        fun openFirst() { if (field.text.isNotBlank()) results.firstOrNull()?.let(keys::open) }

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previous: android.graphics.Rect?) {
            super.onFocusChanged(gainFocus, direction, previous)
            showHint()
            invalidate()
        }

        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> if (selected > 0) selected-- else if (event.repeatCount == 0) type()
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> if (selected < results.lastIndex) selected++
                KeyEvent.KEYCODE_DPAD_LEFT -> selected = maxOf(0, selected - shown)
                KeyEvent.KEYCODE_DPAD_RIGHT -> selected = maxOf(0, minOf(results.lastIndex, selected + shown))
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 ->
                    if (event.repeatCount == 0) results.getOrNull(selected)?.let(keys::open)
                KeyEvent.KEYCODE_POUND -> if (event.repeatCount == 0) type()
                else -> return super.onKeyDown(keyCode, event)
            }
            invalidate()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            val pad = px(8f).toFloat()
            first = first.coerceIn(maxOf(0, selected - shown + 1), maxOf(0, selected))
            var y = 0f
            text.textSize = px(14f).toFloat()
            text.color = DIM
            text.typeface = Typeface.DEFAULT
            if (heading.isNotEmpty()) {
                text.write(canvas, heading, pad, y + line / 2f, Paint.Align.LEFT)
                y += line
            }
            for (i in first until results.size) {
                if (y >= height) break
                val r = results[i]
                val here = i == selected && isFocused
                if (here) {
                    fill.color = SELECTED
                    canvas.drawRect(0f, y, width.toFloat(), y + row, fill)
                }
                text.textSize = px(17f).toFloat()
                text.color = if (here) Color.BLACK else Color.WHITE
                text.typeface = if (here) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                val word = TextUtils.ellipsize(r.name, text, width - 2 * pad, TextUtils.TruncateAt.END).toString()
                val both = tall && r.note.isNotEmpty()
                text.write(canvas, word, pad, y + if (both) px(12f).toFloat() else row / 2f, Paint.Align.LEFT)
                val x = if (both) pad else 2 * pad + text.measureText(word)
                text.textSize = px(13f).toFloat()
                text.typeface = Typeface.DEFAULT
                text.color = if (here) Color.BLACK else DIM
                if (x < width - 3 * pad) text.write(canvas, TextUtils.ellipsize(r.note, text, width - pad - x, TextUtils.TruncateAt.END).toString(), x, y + if (both) px(28f).toFloat() else row / 2f, Paint.Align.LEFT)
                y += row
            }
        }
    }
}
