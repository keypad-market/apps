package io.github.djmcc34.rabbithole

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.write

/** An article that was opened, and the place in it: item [item] of part [part], [dy] pixels down. [goal] is a heading to go to when it is there. */
class Page(var key: Key, val fromSaved: Boolean = false, var goal: String? = null, var part: Int = 0, var item: Int = 0, var dy: Int = 0) {
    var article: Article? = null
    var asking = Asking()
    var message: String? = null // why it can't be shown
    var linkPart = -1 // the selected link, if any
    var link = -1
}

/** Draws an article part by part. The host brings the parts when they are wanted. */
class ReaderView(context: Context, private val host: Host) : View(context) {
    interface Host {
        fun want(page: Page, part: Int)
        fun open(target: String)
        fun again()
        fun contents()
        fun textSize()
        fun menu()
        fun back()
    }

    private var page = Page(Key("", ""))
    private var laid = arrayOfNulls<Laid>(0)
    private var asked = BooleanArray(0)
    private var failed = arrayOfNulls<String>(0)
    private var upwards = false
    private val black = ForegroundColorSpan(Color.BLACK)
    private val yellow = BackgroundColorSpan(SELECTED)
    private val fill = Paint()
    private val line = Paint().apply { style = Paint.Style.STROKE }
    private val bars = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var notice: StaticLayout? = null

    /** On the right in the bar above: whether the article is saved. */
    var mark = ""
        set(value) {
            field = value
            invalidate()
        }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    fun px(size: Float) = (size * resources.displayMetrics.heightPixels / 320f + 0.5f).toInt()
    private val bar get() = px(25.6f)
    private val pad get() = px(7f)
    private val room get() = height - 2 * bar
    val textWidth get() = resources.displayMetrics.widthPixels - 2 * pad
    private val titleHeight get() = px(30f)
    private val waitHeight get() = px(28f)
    private val parts get() = page.article?.parts ?: emptyList()

    // === SECTION: What is shown ===

    /** Shows [newPage] from the start: also when its article has arrived, or the size of the text has changed. */
    fun show(newPage: Page) {
        page = newPage
        laid = arrayOfNulls(parts.size)
        asked = BooleanArray(parts.size)
        failed = arrayOfNulls(parts.size)
        upwards = false
        notice = null
        page.goal?.let { goal ->
            page.article?.contents?.firstOrNull { it.anchor == goal || it.anchor == goal.replace(' ', '_') }?.let { page.part = it.part; page.item = 0; page.dy = 0 }
        }
        page.part = page.part.coerceIn(0, maxOf(0, parts.lastIndex))
        ask()
        invalidate()
    }

    fun isShowing(other: Page) = page === other

    fun arrived(i: Int, part: Laid) {
        val before = heightOf(i)
        val y = if (i == page.part) dyInPart() else 0
        laid[i] = part
        failed[i] = null
        if (i == page.linkPart) select(i, page.link)
        if (i == page.part) {
            val goal = page.goal?.let { goal -> part.items.firstOrNull { it.anchor == goal || it.anchor == goal.replace(' ', '_') } }
            if (goal != null) place(i, goal.top - px(3f))
            else if (upwards && page.item == 0) place(i, part.height - before + y) // came from below, so its end is what is wanted
            page.goal = null
        }
        scroll(0)
    }

    fun failed(i: Int, message: String) {
        failed[i] = message
        asked[i] = false
        invalidate()
    }

    fun jump(entry: Entry) {
        page.goal = entry.anchor
        page.part = entry.part
        page.item = 0
        page.dy = 0
        unselect()
        upwards = false
        laid.getOrNull(entry.part)?.let { arrived(entry.part, it) }
        scroll(0)
    }

    private fun heightOf(i: Int) = laid[i]?.height ?: (waitHeight + if (parts[i].title.isEmpty()) 0 else titleHeight)

    /** Asks for what is on the screen and a bit further, two parts at a time. */
    private fun ask() {
        if (parts.isEmpty()) return
        var waiting = asked.indices.count { asked[it] && laid[it] == null }
        fun want(i: Int) {
            if (laid[i] != null || asked[i] || failed[i] != null || waiting >= 2) return
            waiting++
            asked[i] = true
            host.want(page, i)
        }
        var y = -dyInPart()
        var i = page.part
        while (i < parts.size && y < room * 5 / 2) {
            want(i)
            y += heightOf(i++)
        }
        if (page.part > 0 && dyInPart() < room) want(page.part - 1)
    }

    // === SECTION: Moving ===

    private fun dyInPart(): Int {
        val here = laid.getOrNull(page.part) ?: return if (page.item == 0) page.dy.coerceIn(0, waitHeight + titleHeight) else 0
        val item = here.items.getOrNull(page.item) ?: return 0
        return (if (page.item == 0) 0 else item.top) + page.dy
    }

    private fun place(part: Int, y: Int) {
        page.part = part
        val items = laid[part]?.items
        page.item = if (items == null) 0 else maxOf(0, items.indexOfLast { it.top <= y })
        page.dy = y - if (items == null || page.item == 0) 0 else items[page.item].top
    }

    /** Down, or up when [pixels] is negative, but never past the ends. */
    private fun scroll(pixels: Int) {
        if (parts.isEmpty()) return
        if (pixels != 0) upwards = pixels < 0
        if (laid[page.part] != null || page.item == 0) {
            var p = page.part
            var y = dyInPart() + pixels
            fun coming(i: Int) = laid[i] == null && failed[i] == null
            while (y >= heightOf(p) && p < parts.lastIndex && !(pixels > 0 && coming(p))) y -= heightOf(p++)
            if (pixels > 0 && coming(p)) y = minOf(y, if (p == page.part) dyInPart() else 0) // nobody wants to run past a part that is still loading
            val below = heightOf(p) - y + (p + 1 until parts.size).sumOf(::heightOf)
            if (below < room) y -= room - below
            while (y < 0 && p > 0) y += heightOf(--p)
            place(p, maxOf(0, y))
        }
        if (laid.getOrNull(page.linkPart) != null && laid[page.part] != null && selected()?.let { isVisible(page.linkPart, it) } != true) unselect()
        ask()
        invalidate()
    }

    /** Where part [i] starts, seen from the top of the screen. */
    private fun startOf(i: Int): Int {
        val y = -dyInPart()
        return if (i >= page.part) y + (page.part until i).sumOf(::heightOf) else y - (i until page.part).sumOf(::heightOf)
    }

    private fun selected() = laid.getOrNull(page.linkPart)?.places?.getOrNull(page.link)

    private fun isVisible(part: Int, place: Place) = startOf(part).let { it + place.bottom > px(8f) && it + place.top < room - px(8f) }

    private fun unselect() {
        selected()?.let { val text = laid[page.linkPart]!!.items[it.item].text; text.removeSpan(black); text.removeSpan(yellow) }
        page.linkPart = -1
        page.link = -1
    }

    private fun select(part: Int, i: Int) {
        unselect()
        page.linkPart = part
        page.link = i
        val place = selected() ?: return
        val text = laid[part]!!.items[place.item].text
        text.setSpan(yellow, place.start, place.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(black, place.start, place.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
    }

    /** The next link, or the last one when [step] is -1. When it is far away, only a bit in its direction. */
    private fun nextLink(step: Int) {
        if (parts.isEmpty()) return
        var p = page.part
        var i: Int
        if (selected() != null) {
            p = page.linkPart
            i = page.link + step
        } else {
            val shown = (page.part until parts.size).takeWhile { startOf(it) < room }.flatMap { q -> laid[q]?.places.orEmpty().indices.filter { isVisible(q, laid[q]!!.places[it]) }.map { q to it } }
            val first = if (step > 0) shown.firstOrNull() else shown.lastOrNull()
            if (first != null) {
                select(first.first, first.second)
                return invalidate()
            }
            if (step > 0) p = (page.part until parts.size).takeWhile { startOf(it) < room }.lastOrNull() ?: p
            i = laid[p]?.places?.let { places -> if (step > 0) places.indexOfFirst { startOf(p) + it.top >= room - px(8f) }.let { if (it < 0) places.size else it } else places.indexOfLast { startOf(p) + it.bottom <= px(8f) } } ?: 0
        }
        while (laid.getOrNull(p) != null && i !in laid[p]!!.places.indices) {
            p += step
            i = if (step > 0) 0 else laid.getOrNull(p)?.places?.lastIndex ?: 0
        }
        val place = laid.getOrNull(p)?.places?.getOrNull(i) ?: return scroll(step * room * 2 / 3)
        val start = startOf(p)
        val margin = px(22f)
        val move = if (start + place.top < margin) start + place.top - margin else if (start + place.bottom > room - margin) start + place.bottom - room + margin else 0
        if (Math.abs(move) > room * 2 / 3) return scroll(step * room * 2 / 3)
        select(p, i)
        scroll(move)
    }

    private fun failedOnScreen() = (page.part until parts.size).takeWhile { startOf(it) < room }.firstOrNull { failed[it] != null }

    private fun press() {
        val target = selected()?.target
        if (page.message != null) host.again()
        else if (target != null) host.open(target)
        else failedOnScreen()?.let {
            failed.fill(null)
            scroll(0)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> scroll(px(48f))
            KeyEvent.KEYCODE_DPAD_UP -> scroll(-px(48f))
            KeyEvent.KEYCODE_8 -> scroll(room - px(30f))
            KeyEvent.KEYCODE_2 -> scroll(-room + px(30f))
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> nextLink(1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> nextLink(-1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (first) press()
            KeyEvent.KEYCODE_POUND -> if (first) host.contents()
            KeyEvent.KEYCODE_STAR -> if (first) host.textSize()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) host.menu()
            KeyEvent.KEYCODE_BACK -> if (first) host.back()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    // === SECTION: Drawing ===

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        if (parts.isEmpty()) notice(canvas, page.message ?: context.getString(R.string.loading)) else {
            canvas.save()
            canvas.clipRect(0, bar, width, height - bar)
            canvas.translate(0f, bar.toFloat())
            var y = -dyInPart()
            var p = page.part
            while (p < parts.size && y < room) {
                part(canvas, p, y)
                y += heightOf(p++)
            }
            canvas.restore()
        }
        bars(canvas)
    }

    private fun part(canvas: Canvas, p: Int, y: Int) {
        val here = laid[p]
        if (here == null) {
            var top = y
            bars.typeface = Typeface.DEFAULT_BOLD
            if (parts[p].title.isNotEmpty()) {
                bars.textSize = px(18f).toFloat()
                bars.color = SELECTED
                bars.write(canvas, cut(parts[p].title, (width - 2 * pad).toFloat()), pad.toFloat(), top + titleHeight / 2f, Paint.Align.LEFT)
                top += titleHeight
            }
            bars.typeface = Typeface.DEFAULT
            bars.textSize = px(14f).toFloat()
            bars.color = DIM
            bars.write(canvas, cut(failed[p] ?: context.getString(R.string.loading), (width - 2 * pad).toFloat()), pad.toFloat(), top + waitHeight / 2f, Paint.Align.LEFT)
            return
        }
        for (i in here.items.indices) {
            val item = here.items[i]
            val top = y + item.top
            if (top + item.height < 0) continue
            if (top > room) break
            val isHere = p == page.linkPart && selected()?.item == i
            if (item.kind == 'I') {
                line.color = if (isHere) SELECTED else DIM
                line.strokeWidth = if (isHere) px(2f).toFloat() else px(1f).toFloat()
                canvas.drawRect(pad.toFloat(), top - px(3f).toFloat(), (width - pad).toFloat(), top + item.height + px(3f).toFloat(), line)
            }
            if (item.kind == 'T') {
                fill.color = HEADER
                val x = if (item.x == 0) width - pad - px(4f) else pad
                canvas.drawRect(x.toFloat(), top.toFloat(), (x + px(4f)).toFloat(), (top + item.height).toFloat(), fill)
            }
            canvas.save()
            canvas.translate((pad + item.x).toFloat(), top.toFloat())
            item.layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun notice(canvas: Canvas, message: String) {
        bars.textSize = px(17f).toFloat()
        bars.color = Color.WHITE
        val l = notice?.takeIf { it.text.toString() == message } ?: StaticLayout.Builder.obtain(message, 0, message.length, TextPaint(bars), width - 4 * pad).build().also { notice = it }
        canvas.save()
        canvas.translate(2f * pad, (height - l.height) / 2f)
        l.draw(canvas)
        canvas.restore()
    }

    private fun bars(canvas: Canvas) {
        fill.color = HEADER
        canvas.drawRect(0f, 0f, width.toFloat(), bar.toFloat(), fill)
        canvas.drawRect(0f, (height - bar).toFloat(), width.toFloat(), height.toFloat(), fill)
        if (parts.isNotEmpty()) { // roughly where we are: the parts are taken as equally long
            fill.color = SELECTED
            val at = (page.part + dyInPart().toFloat() / heightOf(page.part)) / parts.size
            canvas.drawRect((width - px(3f)).toFloat(), bar + (room - px(16f)) * at, width.toFloat(), bar + (room - px(16f)) * at + px(16f), fill)
        }
        bars.typeface = Typeface.DEFAULT
        bars.textSize = px(15f).toFloat()
        bars.color = DIM
        bars.write(canvas, mark, (width - pad).toFloat(), bar / 2f, Paint.Align.RIGHT)
        val titleRoom = width - 3 * pad - bars.measureText(mark)
        bars.color = Color.WHITE
        val menu = context.getString(R.string.menu)
        bars.write(canvas, menu, pad.toFloat(), height - bar / 2f, Paint.Align.LEFT)
        bars.write(canvas, cut(hint(), width - 4 * pad - bars.measureText(menu)), (width - pad).toFloat(), height - bar / 2f, Paint.Align.RIGHT)
        bars.typeface = Typeface.DEFAULT_BOLD
        bars.textSize = px(17f).toFloat()
        bars.write(canvas, cut(page.key.title, titleRoom), pad.toFloat(), bar / 2f, Paint.Align.LEFT)
        bars.typeface = Typeface.DEFAULT
    }

    private fun hint(): String {
        val target = selected()?.target
        return when {
            page.message != null -> context.getString(R.string.ok_again)
            parts.isEmpty() -> ""
            target == null -> context.getString(if (failedOnScreen() != null) R.string.ok_again else R.string.pick_link)
            target.startsWith("p:") -> context.getString(R.string.ok_picture)
            target.startsWith("e:") -> context.getString(R.string.ok_web)
            else -> context.getString(R.string.ok_to, target.removePrefix("w:").removePrefix("x:").replace('_', ' '))
        }
    }

    private fun cut(s: String, room: Float) = TextUtils.ellipsize(s, bars, room, TextUtils.TruncateAt.END).toString()
}
