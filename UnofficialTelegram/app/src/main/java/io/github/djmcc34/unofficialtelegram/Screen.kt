package io.github.djmcc34.unofficialtelegram

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import org.drinkless.tdlib.TdApi

val BACKGROUND = Color.parseColor("#101820")
val HEADER = Color.parseColor("#2C3A47")
val SELECTED = Color.parseColor("#FFD600")
val DIM = Color.parseColor("#A9B6C2")
val FIELD = Color.parseColor("#1B2732")
val MINE = Color.parseColor("#24506B")

fun showText(context: Context, text: CharSequence) {
    AlertDialog.Builder(context).setMessage(text).setPositiveButton(R.string.ok, null).show()
        .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
}

/** Asks, with "No" chosen beforehand. */
fun confirmNo(context: Context, text: String, action: () -> Unit) {
    AlertDialog.Builder(context)
        .setMessage(text)
        .setPositiveButton(R.string.yes) { _, _ -> action() }
        .setNegativeButton(R.string.no, null)
        .show()
        .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
}

/** Asks something with more than two answers. The one at [first] is chosen beforehand. */
fun choose(context: Context, text: String, actions: List<Pair<Int, () -> Unit>>, first: Int = 0) {
    val question = TextView(context).apply {
        this.text = text
        setTextColor(Color.WHITE)
        val size = context.resources.displayMetrics.heightPixels / 320f
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 15 * size)
        val gap = (14 * size).toInt()
        setPadding(gap, gap, gap, gap / 2)
    }
    AlertDialog.Builder(context)
        .setCustomTitle(question)
        .setItems(actions.map { context.getString(it.first) }.toTypedArray()) { _, i -> actions[i].second() }
        .show().listView.setSelection(first)
}

fun showMenu(context: Context, actions: List<Pair<Int, () -> Unit>>) {
    AlertDialog.Builder(context)
        .setItems(actions.map { context.getString(it.first) }.toTypedArray()) { _, i -> actions[i].second() }
        .show()
}

/** What is wrong with the connection, or 0. */
fun connectionText(): Int = when (Telegram.connection) {
    is TdApi.ConnectionStateReady -> 0
    is TdApi.ConnectionStateWaitingForNetwork -> R.string.no_network
    is TdApi.ConnectionStateUpdating -> R.string.updating
    else -> R.string.connecting
}

/** What the drawn screens have in common: a bar above and below, and text. Sizes are for a screen 320 pixels high. */
abstract class Screen(context: Context) : View(context) {
    protected val fill = Paint()
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    protected val unit get() = height / 320f
    protected val bar get() = (26 * unit).toInt()
    protected val foot get() = (23 * unit).toInt()
    protected open val page get() = height - bar - foot

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    /** Without a [title] there is only the bar below. */
    protected fun drawBars(canvas: Canvas, title: String?, right: String, hint: Int, left: Int = R.string.menu) {
        fill.color = HEADER
        if (title != null) canvas.drawRect(0f, 0f, width.toFloat(), bar.toFloat(), fill)
        canvas.drawRect(0f, (height - foot).toFloat(), width.toFloat(), height.toFloat(), fill)
        val used = if (title == null || right.isEmpty()) 0f else drawText(canvas, right, 234f, 13f, 13f, DIM, right = true, room = 120f) + 10
        if (title != null) drawText(canvas, title, 6f, 13f, 16f, Color.WHITE, bold = true, room = width / unit - 12 - used)
        drawText(canvas, context.getString(left), 6f, 308.5f, 14f, Color.WHITE)
        if (hint != 0) drawText(canvas, context.getString(hint), 234f, 308.5f, 14f, Color.WHITE, right = true)
    }

    protected fun lines(
        s: CharSequence, size: Float, color: Int, bold: Boolean = false, room: Float = 228f, max: Int = Int.MAX_VALUE, center: Boolean = false,
    ): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        paint.textSize = size * unit
        paint.color = color
        if (bold) paint.typeface = Typeface.DEFAULT_BOLD
        return StaticLayout.Builder.obtain(s, 0, s.length, paint, maxOf(1, (room * unit).toInt()))
            .setIncludePad(false)
            .setLineSpacing(2 * unit, 1f)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .setAlignment(if (center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(max)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
    }

    /** [x] and [y] in pixels. */
    protected fun draw(canvas: Canvas, layout: Layout, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    protected fun textWidth(s: String, size: Float, bold: Boolean = false): Float {
        text.textSize = size * unit
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        return text.measureText(s) / unit
    }

    /** Draws one line, in units of 1/320 of the height, and returns its width. */
    protected fun drawText(
        canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, right: Boolean = false,
        room: Float = Float.MAX_VALUE,
    ): Float {
        text.color = color
        text.textSize = size * unit
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
        val fitting = TextUtils.ellipsize(s, text, room * unit, TextUtils.TruncateAt.END).toString()
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(fitting, x * unit, (y + size * 0.36f) * unit, text)
        return text.measureText(fitting) / unit
    }
}
