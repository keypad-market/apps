package io.github.djmcc34.mailslot

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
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
import android.widget.ScrollView
import android.widget.TextView

/** What the screens for typing have in common: the bars, the fields, the keys and the keyboard. */
abstract class Form(context: Context) : LinearLayout(context) {
    protected val title = label(16f, Color.WHITE).apply { typeface = Typeface.DEFAULT_BOLD }
    protected val corner = label(13f, DIM)
    protected val okHint = label(14f, Color.WHITE)
    protected val status = label(14f, SELECTED)
    protected val content = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(px(6f), px(3f), px(6f), px(6f))
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(BACKGROUND)
        addView(bar(title, corner), LayoutParams(LayoutParams.MATCH_PARENT, px(26f)))
        val middle = ScrollView(context).apply {
            isFocusable = false
            isFillViewport = true
            addView(content)
        }
        addView(middle, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(bar(label(14f, Color.WHITE).apply { setText(R.string.menu) }, okHint), LayoutParams(LayoutParams.MATCH_PARENT, px(23f)))
        // The keyboard lies over the window, just above the bottom bar. Keep what is typed out from under it.
        setOnApplyWindowInsetsListener { _, insets ->
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            // The phone's keyboard draws 8 pixels more than it says.
            val covered = if (keyboard == 0) 0 else maxOf(0, keyboard - px(23f) + px(10f))
            val at = middle.layoutParams as LayoutParams
            if (at.bottomMargin != covered) {
                at.bottomMargin = covered
                middle.layoutParams = at
            }
            insets
        }
    }

    private fun bar(left: TextView, right: TextView) = LinearLayout(context).apply {
        setBackgroundColor(HEADER)
        setPadding(px(6f), 0, px(6f), 0)
        gravity = Gravity.CENTER_VERTICAL
        addView(left.apply { isSingleLine = true }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(right)
    }

    // The screen is 320 pixels high, whatever Android thinks its density is.
    protected fun px(size: Float) = (size * resources.displayMetrics.heightPixels / 320f + 0.5f).toInt()
    protected fun TextView.textSizePx(size: Float) = setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())

    protected fun label(size: Float, color: Int) = TextView(context).apply {
        textSizePx(size)
        setTextColor(color)
        setPadding(0, px(2f), 0, px(1f))
    }

    /** [ok] is what the bottom bar says about the OK key while this field has the focus. */
    protected fun field(type: Int, ok: Int): EditText = EditText(context).apply {
        inputType = InputType.TYPE_CLASS_TEXT or type
        imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        textSizePx(16f)
        setTextColor(Color.WHITE)
        framed(ok)
    }

    private fun TextView.framed(ok: Int) {
        setPadding(px(5f), px(3f), px(5f), px(3f))
        fun frame(focused: Boolean) {
            background = GradientDrawable().apply {
                setColor(FIELD)
                setStroke(px(2f), if (focused) SELECTED else FIELD)
            }
        }
        frame(false)
        setOnFocusChangeListener { _, focused ->
            frame(focused)
            if (focused) okHint.setText(ok)
        }
    }

    /** A line that can be chosen like a field. */
    protected fun button(text: String, ok: Int, action: () -> Unit) = label(15f, Color.WHITE).apply {
        this.text = text
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.MIDDLE
        isFocusable = true
        setOnClickListener { action() }
        framed(ok)
    }

    /** The center key, unless the keyboard needs it first, or the keyboard's own Enter. */
    protected fun onOk(field: EditText, action: () -> Unit) {
        field.setOnKeyListener { _, keyCode, event ->
            if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) action()
            true
        }
        field.setOnEditorActionListener { _, _, event ->
            if (event == null) action()
            true
        }
    }

    protected fun EditText.onChange(action: () -> Unit) = addTextChangedListener(object : TextWatcher {
        override fun afterTextChanged(s: Editable) = action()
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
    })

    protected fun edit(field: EditText, cursor: Int = field.text.length) {
        field.requestFocus()
        field.setSelection(cursor)
        field.post { keyboard().showSoftInput(field, 0) }
    }

    private fun keyboard() = context.getSystemService(InputMethodManager::class.java)
    protected fun hideKeyboard() = keyboard().hideSoftInputFromWindow(windowToken, 0)

    protected fun say(text: Int) {
        status.setText(text)
        status.visibility = View.VISIBLE
        status.post { status.requestRectangleOnScreen(Rect(0, 0, status.width, status.height)) }
    }

    protected fun choose(actions: List<Pair<Int, () -> Unit>>) {
        AlertDialog.Builder(context)
            .setItems(actions.map { context.getString(it.first) }.toTypedArray()) { _, i -> actions[i].second() }
            .show()
    }

    protected abstract fun showMenu()
    protected abstract fun leave()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU ->
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) showMenu()
            KeyEvent.KEYCODE_BACK -> if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) leave()
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }
}
