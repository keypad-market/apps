package io.github.djmcc34.unofficialtelegram

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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

/** One question to answer by typing. [start] is filled in beforehand. */
class Question(
    val label: String, val hint: String, val inputType: Int, val start: String = "", val title: Int = R.string.log_in, val ok: Int = R.string.ok_next,
    val answer: (String) -> Unit,
)

/** The screen for typing a number, a code, a password or what to search for. What is typed stays when it is refused. */
class AskForm(context: Context, private val menu: () -> Unit, private val leave: () -> Unit) : LinearLayout(context) {
    private val corner = label(13f, DIM)
    private val title = label(16f, Color.WHITE)
    private val right = label(14f, Color.WHITE)
    private val name = label(13f, DIM)
    private val hint = label(14f, Color.WHITE)
    private val status = label(14f, SELECTED)
    private val field = EditText(context)
    private var question: Question? = null

    /** While Telegram checks the answer. */
    var busy = false
        private set

    init {
        orientation = VERTICAL
        setBackgroundColor(BACKGROUND)
        title.typeface = Typeface.DEFAULT_BOLD
        addView(bar(title, corner), LayoutParams(LayoutParams.MATCH_PARENT, px(26f)))
        field.apply {
            textSizePx(18f)
            setTextColor(Color.WHITE)
            setPadding(px(5f), px(3f), px(5f), px(3f))
            background = GradientDrawable().apply {
                setColor(FIELD)
                setStroke(px(2f), SELECTED)
            }
            setOnKeyListener { _, keyCode, event ->
                if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) return@setOnKeyListener false
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) send()
                true
            }
            setOnEditorActionListener { _, _, event ->
                if (event == null) send()
                true
            }
        }
        val content = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(px(6f), px(3f), px(6f), px(6f))
            for (v in listOf(name, field, status, hint)) addView(v)
        }
        val middle = ScrollView(context).apply {
            isFocusable = false
            isFillViewport = true
            addView(content)
        }
        addView(middle, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        val left = label(14f, Color.WHITE).apply { setText(R.string.menu) }
        addView(bar(left, right), LayoutParams(LayoutParams.MATCH_PARENT, px(23f)))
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
    private fun px(size: Float) = (size * resources.displayMetrics.heightPixels / 320f + 0.5f).toInt()
    private fun TextView.textSizePx(size: Float) = setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())

    private fun label(size: Float, color: Int) = TextView(context).apply {
        textSizePx(size)
        setTextColor(color)
        setPadding(0, px(2f), 0, px(1f))
    }

    fun show(question: Question) {
        this.question = question
        busy = false
        title.setText(question.title)
        right.setText(question.ok)
        name.text = question.label
        hint.text = question.hint
        status.visibility = View.GONE
        field.inputType = question.inputType
        field.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        field.setText(question.start)
        field.setSelection(field.text.length)
        field.requestFocus()
        field.post { keyboard().showSoftInput(field, 0) }
        connectionChanged()
    }

    fun hide() {
        if (question == null) return
        question = null
        field.setText("") // it may be a password
        keyboard().hideSoftInputFromWindow(windowToken, 0)
    }

    fun connectionChanged() {
        val trouble = connectionText()
        if (trouble == 0) corner.text = "" else corner.setText(trouble)
    }

    private fun keyboard() = context.getSystemService(InputMethodManager::class.java)

    private fun send() {
        if (busy || field.text.isBlank()) return
        busy = true
        say(context.getString(R.string.checking))
        question?.answer?.invoke(field.text.toString())
    }

    /** The answer was refused. */
    fun refused(why: String) {
        busy = false
        say(why)
    }

    private fun say(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU ->
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) menu()
            KeyEvent.KEYCODE_BACK -> if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) leave()
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }
}
