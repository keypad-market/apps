package io.github.djmcc34.dogear

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** A rectangle on a page, in the page's own points. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** The size of a page, and the part of it with something on it. */
class Sheet(val width: Float, val height: Float, val ink: Box)

/** How many times wider than the screen. 1 is fit width. */
val ZOOMS = listOf(1f, 1.25f, 1.5f, 2f, 2.5f, 3f, 4f, 6f, 8f, 12f, 16f)

/** How a page lies under a screen of [viewWidth] by [viewHeight] pixels. */
class Frame(private val sheet: Sheet, crop: Boolean, viewWidth: Int, viewHeight: Int, zoom: Float) {
    val box = if (crop) sheet.ink else Box(0f, 0f, sheet.width, sheet.height)
    val scale = viewWidth / (box.right - box.left) * zoom

    /** What fits on the screen, in points. */
    val wide = viewWidth / scale
    val tall = viewHeight / scale
    val lastTop = max(box.top, box.bottom - tall)

    fun left(x: Float) = x.coerceIn(box.left, max(box.left, box.right - wide))
    fun top(y: Float) = y.coerceIn(box.top, lastTop)

    /** What to draw when the screen shows the page from [left], [top]: [margin] screens more on each side, so moving is instant. */
    fun tile(left: Float, top: Float, margin: Float = 0.5f) = Box(
        max(min(box.left, left), left - wide * margin).coerceAtLeast(0f),
        max(min(box.top, top), top - tall * margin).coerceAtLeast(0f),
        min(max(box.right, left + wide), left + wide * (1 + margin)).coerceAtMost(sheet.width),
        min(max(box.bottom, top + tall), top + tall * (1 + margin)).coerceAtMost(sheet.height),
    )

    /** Whether a drawn [tile] still reaches far enough around the screen. */
    fun enough(tile: Box, left: Float, top: Float): Boolean {
        val need = tile(left, top, 0.2f)
        val slack = 1 / scale
        return tile.left <= need.left + slack && tile.top <= need.top + slack &&
            tile.right >= need.right - slack && tile.bottom >= need.bottom - slack
    }
}

fun pixels(points: Float, scale: Float) = ceil(points * scale - 0.01f).toInt().coerceAtLeast(1)

/**
 * Finds the white margins of a page from a small picture of it: [shades] has [w] by [h] values from 0 (black) to 255.
 * When in doubt it keeps too much: cutting off text is worse than showing some margin.
 */
fun sheet(width: Float, height: Float, shades: IntArray, w: Int, h: Int): Sheet {
    val counts = IntArray(16)
    for (s in shades) counts[s shr 4]++
    val paper = counts.indices.maxBy { counts[it] } * 16 + 8
    fun ink(x: Int, y: Int) = abs(shades[y * w + x] - paper) > 40

    // The dark edges that scanners leave: nearly solid lines right at the side of the page.
    fun edge(lines: Int, length: Int, isInk: (Int, Int) -> Boolean): Int {
        val most = (lines * 0.08f).toInt()
        val dark = (0..most).firstOrNull { line -> (0 until length).count { isInk(line, it) } < length * 0.95f } ?: return 0
        return if (dark == 0) 0 else dark + 1 // and the half dark line next to it
    }
    val x0 = edge(w, h) { a, b -> ink(a, b) }
    val x1 = w - edge(w, h) { a, b -> ink(w - 1 - a, b) }
    val y0 = edge(h, w) { a, b -> ink(b, a) }
    val y1 = h - edge(h, w) { a, b -> ink(b, h - 1 - a) }

    // One dark dot alone is dust.
    val columns = (x0 until x1).filter { x -> (y0 until y1).count { ink(x, it) } > 1 }
    val rows = (y0 until y1).filter { y -> (x0 until x1).count { ink(it, y) } > 1 }
    val whole = Box(0f, 0f, width, height)
    if (columns.isEmpty() || rows.isEmpty()) return Sheet(width, height, whole)

    val pad = width * 0.015f
    var left = columns.first() * width / w - pad
    var right = (columns.last() + 1) * width / w + pad
    // A page with only a number or a short title would otherwise become huge.
    val missing = width * 0.6f - (right - left)
    if (missing > 0) {
        left = (left - missing / 2).coerceIn(0f, width * 0.4f)
        right = left + width * 0.6f
    }
    return Sheet(width, height, Box(
        max(0f, left), max(0f, rows.first() * height / h - pad),
        min(width, right), min(height, (rows.last() + 1) * height / h + pad),
    ))
}
