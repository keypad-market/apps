package io.github.djmcc34.rabbithole

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.TabStopSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.SELECTED

private val LINK = Color.parseColor("#9CCBFF")

class Item(val kind: Char, val text: SpannableStringBuilder, val layout: StaticLayout, val x: Int, val top: Int, val height: Int, val anchor: String)

/** A link in item [item], [top] to [bottom] in its part. */
class Place(val item: Int, val start: Int, val end: Int, val target: String, val top: Int, val bottom: Int)

/** A part of an article, ready to be drawn. Making it takes a while, so not on the main thread. */
class Laid(val items: List<Item>, val places: List<Place>, val height: Int)

/** [px] gives real pixels for those of a screen with 320 lines. */
fun lay(blocks: List<Block>, width: Int, size: Float, rightToLeft: Boolean, picture: String, px: (Float) -> Int): Laid {
    val items = ArrayList<Item>(blocks.size)
    val places = ArrayList<Place>()
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    val step = px(13f)
    var y = px(4f)
    var stops = IntArray(0)
    var scale = 1f

    blocks.forEachIndexed { i, block ->
        val text = SpannableStringBuilder()
        val before = when (block.kind) {
            'L' -> if (block.target.isEmpty()) "" else block.target + " "
            'I' -> if (block.text.isEmpty()) picture else "$picture: "
            else -> ""
        }
        text.append(before).append(block.text)
        fun span(what: Any, from: Int = 0, to: Int = text.length) = text.setSpan(what, from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        var x = 0
        var textSize = size
        paint.typeface = Typeface.DEFAULT
        when (block.kind) {
            'H' -> {
                textSize *= if (block.level <= 2) 1.3f else if (block.level == 3) 1.15f else 1f
                span(StyleSpan(Typeface.BOLD))
                span(ForegroundColorSpan(SELECTED))
            }
            'N' -> { span(ForegroundColorSpan(DIM)); span(StyleSpan(Typeface.ITALIC)) }
            'I' -> { x = px(5f); textSize *= 0.9f }
            'T' -> x = px(8f)
            'C' -> { paint.typeface = Typeface.MONOSPACE; textSize *= 0.8f }
            'P' -> x = block.level * step
        }
        paint.textSize = textSize
        if (block.kind == 'L') span(LeadingMarginSpan.Standard((block.level - 1) * step, (block.level - 1) * step + paint.measureText(before).toInt()))
        if (block.kind == 'R') {
            if (i == 0 || blocks[i - 1].kind != 'R' || block.level == 1 && blocks[i - 1].level != 1) { // a new table: how wide are its columns?
                val rows = blocks.subList(i, blocks.size).takeWhile { it.kind == 'R' }.map { it.text.split('\t') }
                paint.typeface = Typeface.DEFAULT_BOLD
                val widths = IntArray(rows.maxOf { it.size }) { c -> rows.maxOf { r -> r.getOrNull(c)?.let(paint::measureText) ?: 0f }.toInt() + px(9f) }
                paint.typeface = Typeface.DEFAULT
                scale = minOf(1f, width / widths.sum().toFloat())
                stops = IntArray(widths.size) { c -> (widths.take(c + 1).sum() * scale).toInt() }
            }
            paint.textSize = textSize * scale
            stops.forEach { span(TabStopSpan.Standard(it)) }
        }
        for (s in block.spans) {
            val from = s.start + before.length
            val to = s.end + before.length
            when (s.kind) {
                'b' -> span(StyleSpan(Typeface.BOLD), from, to)
                'i' -> span(StyleSpan(Typeface.ITALIC), from, to)
                'm' -> span(TypefaceSpan("monospace"), from, to)
                '^' -> { span(SuperscriptSpan(), from, to); span(RelativeSizeSpan(0.7f), from, to) }
                '_' -> { span(SubscriptSpan(), from, to); span(RelativeSizeSpan(0.7f), from, to) }
                'L' -> { span(ForegroundColorSpan(LINK), from, to); span(UnderlineSpan(), from, to) }
            }
        }
        val room = maxOf(px(60f), width - x - if (block.kind == 'I') x else 0)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paintOf(paint), room)
            .setTextDirection(if (block.kind == 'C') TextDirectionHeuristics.LTR else if (rightToLeft) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setIncludePad(false).build()
        val around = when (block.kind) {
            'H' -> px(5f)
            'R' -> px(1f)
            'I' -> px(5f)
            'L' -> px(1f)
            else -> px(3f)
        }
        y += around
        val at = items.size
        for (s in block.spans) if (s.kind == 'L' && block.kind != 'I') {
            val from = s.start + before.length
            val to = s.end + before.length
            places += Place(at, from, to, s.target, y + layout.getLineTop(layout.getLineForOffset(from)), y + layout.getLineBottom(layout.getLineForOffset(to - 1)))
        }
        if (block.kind == 'I') places += Place(at, 0, text.length, "p:" + block.target, y, y + layout.height)
        items += Item(block.kind, text, layout, if (rightToLeft && block.kind != 'I') 0 else x, y, layout.height, if (block.kind == 'H') block.target else "")
        y += layout.height + around
    }
    places.sortBy { it.item } // the order inside a block is by place already, but links can lie inside each other
    return Laid(items, places, y + px(6f))
}

private fun paintOf(paint: TextPaint) = TextPaint(paint)
