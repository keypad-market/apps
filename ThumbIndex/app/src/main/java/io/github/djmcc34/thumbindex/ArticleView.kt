package io.github.djmcc34.thumbindex

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.write

private val WORD = Regex("[\\p{L}\\p{N}]+(?:['’-][\\p{L}\\p{N}]+)*")
private val EXAMPLE = Color.parseColor("#9FD3A8")

/** An article in the dictionary and the place in it. [via] is the form that led here, such as ran for run. */
class Page(val number: Int, val via: String? = null, var cursor: Int = 0, var scroll: Int = 0)

/** Shows an article. One of its words is always selected; the arrows move from word to word and the text along with them. */
class ArticleView(context: Context, private val keys: Keys) : View(context) {
    interface Keys {
        fun lookUp(text: String)
        fun favorite()
        fun search()
        fun menu()
        fun back()
    }

    private class Link(val start: Int, val end: Int, val text: String)

    private var word = ""
    private var page = Page(0)
    private var text = SpannableStringBuilder()
    private var links = emptyList<Link>()
    private var layout: StaticLayout? = null
    private val black = ForegroundColorSpan(Color.BLACK)
    private val yellow = BackgroundColorSpan(SELECTED)
    private val fill = Paint()
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val bars = TextPaint(Paint.ANTI_ALIAS_FLAG)
    var isFavorite = false
        set(value) {
            field = value
            invalidate()
        }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    private fun px(size: Float) = (size * resources.displayMetrics.heightPixels / 320f + 0.5f).toInt()
    private val bar get() = px(25.6f)
    private val pad get() = px(7f)
    private val room get() = height - 2 * bar

    fun show(entry: Entry, article: Article, others: List<Entry>, newPage: Page) {
        word = entry.word
        page = newPage
        text = SpannableStringBuilder()
        val found = mutableListOf<Link>()

        fun add(s: String, vararg spans: Any): Int {
            val from = text.length
            text.append(s)
            for (span in spans) text.setSpan(span, from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return from
        }
        fun link(s: String, vararg spans: Any) { found += add(s, *spans).let { Link(it, it + s.length, s) } }
        fun linkEach(s: String, vararg spans: Any) {
            val from = add(s, *spans)
            WORD.findAll(s).forEach { found += Link(from + it.range.first, from + it.range.last + 1, it.value) }
        }
        fun list(name: Int, words: List<String>) {
            if (words.isEmpty()) return
            val from = add(context.getString(name) + " ", ForegroundColorSpan(DIM))
            words.forEachIndexed { i, w ->
                if (i > 0) add(", ")
                link(w)
            }
            text.setSpan(LeadingMarginSpan.Standard(px(12f)), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            add("\n")
        }

        if (word.length > 20) add(word + "\n", AbsoluteSizeSpan(px(18f)), StyleSpan(Typeface.BOLD)) // is cut off in the bar
        if (page.via != null) add(context.getString(R.string.via, page.via, word) + "\n", ForegroundColorSpan(DIM))
        for (base in article.bases) {
            add(context.getString(R.string.form_of) + " ", ForegroundColorSpan(DIM))
            link(base)
            add("\n")
        }
        for (part in article.parts) {
            add(part.name + "\n", ForegroundColorSpan(SELECTED), StyleSpan(Typeface.BOLD), AbsoluteSizeSpan(px(16f)))
            part.senses.forEachIndexed { i, sense ->
                val from = text.length
                if (part.senses.size > 1) add("${i + 1}  ", StyleSpan(Typeface.BOLD), ForegroundColorSpan(DIM))
                linkEach(sense.definition)
                add("\n")
                text.setSpan(LeadingMarginSpan.Standard(0, px(12f)), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                for (example in sense.examples) {
                    val start = text.length
                    linkEach(example, ForegroundColorSpan(EXAMPLE), StyleSpan(Typeface.ITALIC))
                    add("\n")
                    text.setSpan(LeadingMarginSpan.Standard(px(12f)), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                list(R.string.synonyms, sense.synonyms)
                list(R.string.antonyms, sense.antonyms)
                list(R.string.similar, sense.similar)
            }
        }
        for (other in others) {
            add(context.getString(R.string.see_also) + " ", ForegroundColorSpan(DIM))
            link(other.word)
            add("\n")
        }
        links = found
        layout = null
        contentDescription = text
        select(page.cursor)
        invalidate()
    }

    private fun laidOut(): StaticLayout? {
        if (width == 0) return null
        paint.textSize = px(16f).toFloat()
        return layout ?: StaticLayout.Builder.obtain(text, 0, text.length, paint, width - 2 * pad).build().also { layout = it }
    }

    private fun select(i: Int) {
        page.cursor = i.coerceIn(0, maxOf(0, links.size - 1))
        text.removeSpan(black)
        text.removeSpan(yellow)
        val link = links.getOrNull(page.cursor) ?: return
        text.setSpan(yellow, link.start, link.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(black, link.start, link.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Keeps the selected word on the screen, with a line around it. */
    private fun follow() {
        val l = laidOut() ?: return
        val most = maxOf(0, l.height + pad - room)
        val link = links.getOrNull(page.cursor) ?: return
        val first = l.getLineForOffset(link.start)
        val last = l.getLineForOffset(link.end - 1)
        val top = if (page.cursor == 0) 0 else l.getLineTop(maxOf(0, first - 1))
        val bottom = if (page.cursor == links.lastIndex) l.height + pad else l.getLineBottom(minOf(l.lineCount - 1, last + 1))
        page.scroll = page.scroll.coerceAtLeast(bottom - room).coerceAtMost(top).coerceIn(0, most)
    }

    private fun move(i: Int) {
        select(i)
        follow()
        invalidate()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
    }

    /** To the nearest word at least [pixels] further down, or up when it is negative. */
    private fun moveBy(pixels: Int) {
        val l = laidOut() ?: return
        val link = links.getOrNull(page.cursor) ?: return
        val line = l.getLineForOffset(link.start)
        val x = l.getPrimaryHorizontal(link.start)
        val goal = l.getLineForVertical(l.getLineTop(line) + pixels).let { if (it != line) it else if (pixels > 0) line + 1 else line - 1 }
        val lines = links.map { l.getLineForOffset(it.start) }
        val target = if (pixels > 0) lines.filter { it >= goal }.minOrNull() else lines.filter { it <= goal }.maxOrNull()
        if (target == null) return move(if (pixels > 0) links.lastIndex else 0)
        move(links.indices.filter { lines[it] == target }.minByOrNull { Math.abs(l.getPrimaryHorizontal(links[it].start) - x) }!!)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> move(page.cursor - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> move(page.cursor + 1)
            KeyEvent.KEYCODE_DPAD_UP -> moveBy(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveBy(1)
            KeyEvent.KEYCODE_2 -> moveBy(-room * 3 / 4)
            KeyEvent.KEYCODE_8 -> moveBy(room * 3 / 4)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (first) links.getOrNull(page.cursor)?.let { keys.lookUp(it.text) }
            KeyEvent.KEYCODE_STAR -> if (first) keys.favorite()
            KeyEvent.KEYCODE_POUND -> if (first) keys.search()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) keys.menu()
            KeyEvent.KEYCODE_BACK -> if (first) keys.back()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val l = laidOut() ?: return
        follow()
        canvas.save()
        canvas.clipRect(0, bar, width, height - bar)
        canvas.translate(pad.toFloat(), (bar - page.scroll).toFloat())
        l.draw(canvas)
        canvas.restore()

        fill.color = HEADER
        canvas.drawRect(0f, 0f, width.toFloat(), bar.toFloat(), fill)
        canvas.drawRect(0f, (height - bar).toFloat(), width.toFloat(), height.toFloat(), fill)
        val total = l.height + pad
        if (total > room) {
            fill.color = SELECTED
            val top = bar + room.toFloat() * page.scroll / total
            canvas.drawRect((width - px(3f)).toFloat(), top, width.toFloat(), top + room.toFloat() * room / total, fill)
        }
        bars.textSize = px(15f).toFloat()
        bars.color = DIM
        val right = context.getString(if (isFavorite) R.string.star_saved else R.string.star_save)
        bars.write(canvas, right, (width - pad).toFloat(), bar / 2f, Paint.Align.RIGHT)
        val titleRoom = width - 3 * pad - bars.measureText(right)
        bars.color = Color.WHITE
        val menu = context.getString(R.string.menu)
        bars.write(canvas, menu, pad.toFloat(), height - bar / 2f, Paint.Align.LEFT)
        val ok = links.getOrNull(page.cursor)?.let { context.getString(R.string.ok_word, it.text) } ?: ""
        bars.write(canvas, cut(ok, width - 4 * pad - bars.measureText(menu)), (width - pad).toFloat(), height - bar / 2f, Paint.Align.RIGHT)
        bars.typeface = Typeface.DEFAULT_BOLD
        bars.textSize = px(17f).toFloat()
        bars.write(canvas, cut(word, titleRoom), pad.toFloat(), bar / 2f, Paint.Align.LEFT)
        bars.typeface = Typeface.DEFAULT
    }

    private fun cut(s: String, room: Float) = TextUtils.ellipsize(s, bars, room, TextUtils.TruncateAt.END).toString()
}
