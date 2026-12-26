package io.github.djmcc34.translate

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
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

const val LONGEST = 2000 // about half a minute of work

/** The page for writing and the one with the result, between a bar above and below. */
class PageView(context: Context, private val keys: Keys) : LinearLayout(context) {
    interface Keys {
        fun translate()
        fun swap()
        fun favorite()
        fun menu()
        fun back()
        fun edit()
    }

    private fun words(size: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(context).apply {
        look(this, size, color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private val title = words(17f, bold = true).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
    private val info = words(14f, DIM)
    private val ok = words(15f)
    private val foot: View

    val field = object : EditText(context) {
        /** The keyboard would use the star itself, so it is taken before the keyboard sees it. */
        override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
            if (keyCode != KeyEvent.KEYCODE_STAR) return super.onKeyPreIme(keyCode, event)
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) keys.swap()
            return true
        }
    }
    private val source = words(13f, DIM)
    private val result = words(26f, bold = true)
    private val scroll = ScrollView(context)
    private var since = 0L // the press that led to the result began before this
    private var backDown = false

    val writing get() = field.visibility == VISIBLE

    init {
        orientation = VERTICAL
        setBackgroundColor(BACKGROUND)
        addView(bar(title, info))
        field.apply {
            look(this, 22f, Color.WHITE)
            setHintTextColor(DIM)
            background = null
            gravity = Gravity.TOP
            setPadding(px(8f), px(6f), px(8f), px(6f))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            filters = arrayOf(InputFilter.LengthFilter(LONGEST))
            // The first OK takes the word from the keyboard; the next one comes here, as a key or as an action.
            setOnKeyListener { _, keyCode, event ->
                if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) return@setOnKeyListener false
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) keys.translate()
                true
            }
            setOnEditorActionListener { _, _, event ->
                if (event == null) keys.translate()
                true
            }
        }
        addView(field, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        scroll.apply {
            isFocusable = true
            defaultFocusHighlightEnabled = false
            isScrollbarFadingEnabled = false
            scrollBarSize = px(3f)
            verticalScrollbarThumbDrawable = ColorDrawable(SELECTED)
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(px(8f), px(5f), px(8f), px(8f))
                source.maxLines = 3
                source.ellipsize = TextUtils.TruncateAt.END
                addView(source)
                addView(View(context).apply { setBackgroundColor(HEADER) }, LayoutParams(LayoutParams.MATCH_PARENT, px(1f)).apply { setMargins(0, px(4f), 0, px(4f)) })
                addView(result)
            })
        }
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        foot = bar(words(15f).apply { setText(R.string.menu) }, ok)
        addView(foot)
        setOnApplyWindowInsetsListener { _, insets ->
            // The keyboard lies just above the bottom bar, and draws 8 pixels more than it says.
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            field.setPadding(px(8f), px(6f), px(8f), if (keyboard == 0) px(6f) else maxOf(px(6f), keyboard + px(10f) - foot.height))
            insets
        }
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

    fun showTitle(from: String, to: String) {
        title.text = context.getString(R.string.direction, from, to)
        field.hint = context.getString(R.string.write_in, from)
    }

    fun write() {
        field.visibility = VISIBLE
        scroll.visibility = GONE
        info.setText(R.string.star_swap)
        ok.setText(R.string.ok_translate)
        field.requestFocus()
        field.post { if (writing && isAttachedToWindow) keyboard().showSoftInput(field, 0) }
    }

    /** Without [text] it is still being worked on. */
    fun showResult(from: String, text: String?, language: Language, toIt: Boolean) {
        since = SystemClock.uptimeMillis()
        scroll.visibility = VISIBLE
        scroll.requestFocus()
        field.visibility = GONE
        keyboard().hideSoftInputFromWindow(windowToken, 0)
        source.text = from
        result.textLocale = if (toIt) language.locale else java.util.Locale.ENGLISH
        result.text = text ?: context.getString(R.string.working)
        result.setTextColor(if (text == null) DIM else Color.WHITE)
        info.text = ""
        ok.setText(if (text == null) R.string.back_cancel else R.string.ok_edit)
        scroll.scrollTo(0, 0)
    }

    fun showFavorite(favorite: Boolean) = info.setText(if (favorite) R.string.star_saved else R.string.pound_save)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val first = down && event.repeatCount == 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) keys.menu()
            // The keyboard erases with Back. Holding it until the page is empty must not close the app too.
            KeyEvent.KEYCODE_BACK -> if (first) backDown = true else if (!down) {
                if (backDown && !event.isCanceled) keys.back()
                backDown = false
            }
            else -> {
                if (writing) return super.dispatchKeyEvent(event)
                val step = result.lineHeight * 3
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> if (down) scroll.smoothScrollBy(0, -step)
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> if (down) scroll.smoothScrollBy(0, step)
                    KeyEvent.KEYCODE_STAR -> if (first) keys.swap()
                    KeyEvent.KEYCODE_POUND -> if (first) keys.favorite()
                    // After OK in the field, the keyboard can swallow the next press, and only its release arrives.
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (!down && event.downTime > since && !event.isCanceled) keys.edit()
                    else -> return super.dispatchKeyEvent(event)
                }
            }
        }
        return true
    }
}
