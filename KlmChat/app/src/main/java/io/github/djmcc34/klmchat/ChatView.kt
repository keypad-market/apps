package io.github.djmcc34.klmchat

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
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
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED

const val LONGEST = 1000 // letters in a message, about 10 seconds of reading

/** The conversation, the field for the next message, and a bar above and below. */
class ChatView(context: Context, private val keys: Keys) : LinearLayout(context) {
    interface Keys {
        fun send()
        fun stop()
        fun menu()
        fun back()
    }

    private fun words(size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(context).apply {
        look(this, size, color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private val info = words(14f, DIM)
    private val ok = words(15f)
    private val foot: View
    private val said = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(px(8f), px(4f), px(8f), px(6f))
    }
    private val scroll = ScrollView(context)
    private var answer: TextView? = null
    private var follow = true // the newest line stays in sight until you scroll up
    private var backDown = false
    private var since = 0L // when the message was sent

    val field = object : EditText(context) {
        /** With nothing written, the arrows are for the conversation. The keyboard would take them. */
        override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
            if (text.isNotEmpty() || (keyCode != KeyEvent.KEYCODE_DPAD_UP && keyCode != KeyEvent.KEYCODE_DPAD_DOWN)) return super.onKeyPreIme(keyCode, event)
            if (event.action == KeyEvent.ACTION_DOWN) move(keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
            return true
        }
    }

    /** From sending a message until the end of the answer. */
    var busy = false
        private set

    init {
        orientation = VERTICAL
        setBackgroundColor(BACKGROUND)
        addView(bar(words(17f, bold = true).apply { setText(R.string.name) }, info))
        scroll.apply {
            isFocusable = true
            defaultFocusHighlightEnabled = false
            isScrollbarFadingEnabled = false
            scrollBarSize = px(3f)
            verticalScrollbarThumbDrawable = ColorDrawable(SELECTED)
            addView(said)
        }
        said.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (follow) scroll.post { toEnd() } }
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        field.apply {
            look(this, 17f, Color.WHITE)
            setHintTextColor(DIM)
            setHint(R.string.write_here)
            background = null
            gravity = Gravity.TOP
            maxLines = 3
            setPadding(px(8f), px(5f), px(8f), px(5f))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(InputFilter.LengthFilter(LONGEST))
            // The first OK takes the word from the keyboard; the next one comes here, as a key or as an action.
            setOnKeyListener { _, keyCode, event ->
                if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) return@setOnKeyListener false
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) keys.send()
                true
            }
            setOnEditorActionListener { _, _, event ->
                if (event == null) keys.send()
                true
            }
        }
        addView(View(context).apply { setBackgroundColor(HEADER) }, LayoutParams(LayoutParams.MATCH_PARENT, px(1f)))
        addView(field, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        foot = bar(words(15f).apply { setText(R.string.menu) }, ok)
        addView(foot)
        setOnApplyWindowInsetsListener { _, insets ->
            // The keyboard lies just above the bottom bar, and draws 8 pixels more than it says.
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            field.setPadding(px(8f), px(5f), px(8f), if (keyboard == 0) px(5f) else maxOf(px(5f), keyboard + px(10f) - foot.height))
            insets
        }
        clear()
    }

    private fun px(size: Float) = (size * resources.displayMetrics.heightPixels / 320f + 0.5f).toInt()

    private fun look(view: TextView, size: Float, color: Int) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
        view.setTextColor(color)
    }

    private fun bar(left: TextView, right: TextView) = LinearLayout(context).apply {
        setBackgroundColor(HEADER)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(7f), 0, px(7f), 0)
        addView(left, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(right)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, px(25.6f))
    }

    private fun keyboard() = context.getSystemService(InputMethodManager::class.java)

    private fun toEnd() = scroll.scrollTo(0, said.height)

    private fun move(down: Boolean) {
        val end = (said.height - scroll.height).coerceAtLeast(0)
        val to = (scroll.scrollY + (if (down) 1 else -1) * px(60f)).coerceIn(0, end)
        follow = busy && to == end
        scroll.scrollTo(0, to)
    }

    fun write() {
        busy = false
        field.visibility = VISIBLE
        info.text = ""
        ok.setText(R.string.ok_send)
        field.requestFocus()
        field.post { if (!busy && isAttachedToWindow) keyboard().showSoftInput(field, 0) }
    }

    private fun add(view: TextView, above: Float) =
        said.addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = px(above) })

    /** A line from the app itself. */
    private fun note(text: Int) = add(words(14f, DIM).apply { setText(text) }, 4f)

    /** The conversation was full: only the message that is being answered stays. */
    fun startOver(message: String) {
        said.removeAllViews()
        note(R.string.too_long)
        ask(message)
    }

    fun clear() {
        said.removeAllViews()
        answer = null
        note(R.string.hello)
    }

    val empty get() = said.childCount <= 1

    /** The message goes up into the conversation and an answer is on its way. */
    fun ask(text: String) {
        busy = true
        follow = true
        since = SystemClock.uptimeMillis()
        add(words(12f, SELECTED, true).apply { setText(R.string.you) }, 8f)
        add(words(16f).apply { this.text = text }, 0f)
        add(words(12f, SELECTED, true).apply { setText(R.string.klm) }, 8f)
        answer = words(16f, DIM).apply { setText(R.string.reading) }.also { add(it, 0f) }
        ok.setText(R.string.ok_stop)
        scroll.requestFocus()
        field.visibility = GONE
        keyboard().hideSoftInputFromWindow(windowToken, 0)
    }

    fun showAnswer(source: String) {
        val view = answer ?: return
        val s = styled(source)
        view.setTextColor(Color.WHITE)
        view.text = SpannableString(s.text).apply { s.bold.forEach { setSpan(StyleSpan(Typeface.BOLD), it.first, it.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } }
    }

    /** The last message wasn't read: it goes back into the field. */
    fun takeBack(text: String) {
        repeat(4) { said.removeViewAt(said.childCount - 1) }
        answer = null
        field.setText(text)
        field.setSelection(field.text.length)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val first = down && event.repeatCount == 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) keys.menu()
            // The keyboard erases with Back. Holding it until the field is empty must not close the app too.
            KeyEvent.KEYCODE_BACK -> if (first) backDown = true else if (!down) {
                if (backDown && !event.isCanceled) keys.back()
                backDown = false
            }
            else -> {
                if (!busy) return super.dispatchKeyEvent(event)
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> if (down) move(false)
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> if (down) move(true)
                    // The keyboard gives the OK that sent the message twice, and can swallow the next one except for its release.
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (!down && event.downTime > since && !event.isCanceled) keys.stop()
                    else -> return super.dispatchKeyEvent(event)
                }
            }
        }
        return true
    }
}
