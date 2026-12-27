package io.github.djmcc34.tinypoet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.LeadingMarginSpan
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.write

/** The poem with its title, a bar above and below. */
class PoemView(context: Context, private val keys: Keys) : View(context) {
    interface Keys {
        fun ok()
        fun save()
        fun menu()
        fun back()
    }

    var title = ""
        set(value) { field = value; invalidate() }
    var info = ""
        set(value) { field = value; invalidate() }
    var hint = ""
        set(value) { field = value; invalidate() }
    /** Shown when there is no poem. */
    var empty = ""
        set(value) { field = value; invalidate() }
    var text = ""
        set(value) {
            if (value == field) return
            field = value
            layout = null
            invalidate()
        }
    /** While it is written, the screen follows the end unless the reader has scrolled up. */
    var follow = true

    private var scroll = 0
    private var layout: StaticLayout? = null
    private val fill = Paint()
    private val bars = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.SERIF; color = Color.WHITE }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private val bar get() = height * 0.08f
    private val pad get() = width * 0.04f
    private val room get() = (height - 2 * bar - 2 * pad).toInt()

    private fun layout(): StaticLayout {
        layout?.let { return it }
        body.textSize = height * 0.05f
        val s = SpannableString(text)
        s.setSpan(LeadingMarginSpan.Standard(0, (body.textSize * 1.5f).toInt()), 0, s.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        return StaticLayout.Builder.obtain(s, 0, s.length, body, (width - 2 * pad).toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.05f).setIncludePad(false).build().also { layout = it }
    }

    private val lowest get() = (layout().height - room).coerceAtLeast(0)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layout = null
    }

    fun toStart() {
        scroll = 0
        follow = true
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val firstPress = event.repeatCount == 0
        val line = (body.textSize * 1.05f * 2).toInt() // two lines a press
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> { scroll = (scroll - line).coerceAtLeast(0); follow = false }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> { scroll = (scroll + line).coerceAtMost(lowest); follow = scroll >= lowest }
            KeyEvent.KEYCODE_DPAD_LEFT -> { scroll = (scroll - room).coerceAtLeast(0); follow = false }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { scroll = (scroll + room).coerceAtMost(lowest); follow = scroll >= lowest }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (firstPress) keys.ok()
            KeyEvent.KEYCODE_STAR -> if (firstPress) keys.save()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (firstPress) keys.menu()
            KeyEvent.KEYCODE_BACK -> if (firstPress) keys.back()
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val l = layout()
        if (follow) scroll = lowest
        scroll = scroll.coerceIn(0, lowest)
        if (text.isEmpty()) {
            body.textSize = height * 0.05f
            val e = StaticLayout.Builder.obtain(empty, 0, empty.length, body, (width - 2 * pad).toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            canvas.save()
            canvas.translate(pad, (height - e.height) / 2f)
            body.color = DIM
            e.draw(canvas)
            body.color = Color.WHITE
            canvas.restore()
        } else {
            canvas.save()
            canvas.clipRect(0f, bar, width.toFloat(), height - bar)
            canvas.translate(pad, bar + pad - scroll)
            l.draw(canvas)
            canvas.restore()
        }
        // A thin mark on the right shows where in a long poem the screen is.
        if (l.height > room && text.isNotEmpty()) {
            fill.color = HEADER
            val track = height - 2 * bar
            canvas.drawRect(width - 3f, bar, width.toFloat(), height - bar, fill)
            fill.color = SELECTED
            val y = bar + track * scroll / l.height
            canvas.drawRect(width - 3f, y, width.toFloat(), y + track * room / l.height, fill)
        }

        fill.color = HEADER
        canvas.drawRect(0f, 0f, width.toFloat(), bar, fill)
        canvas.drawRect(0f, height - bar, width.toFloat(), height.toFloat(), fill)
        bars.typeface = Typeface.DEFAULT
        bars.textSize = bar * 0.6f
        bars.color = DIM
        bars.write(canvas, info, width - pad, bar / 2, Paint.Align.RIGHT)
        val room = width - 3 * pad - bars.measureText(info)
        bars.color = Color.WHITE
        bars.write(canvas, context.getString(R.string.menu), pad, height - bar / 2, Paint.Align.LEFT)
        bars.write(canvas, hint, width - pad, height - bar / 2, Paint.Align.RIGHT)
        bars.textSize = bar * 0.68f
        bars.typeface = Typeface.DEFAULT_BOLD
        bars.write(canvas, TextUtils.ellipsize(title, bars, room, TextUtils.TruncateAt.END).toString(), pad, bar / 2, Paint.Align.LEFT)
    }
}
