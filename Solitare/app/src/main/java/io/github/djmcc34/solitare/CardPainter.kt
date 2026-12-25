package io.github.djmcc34.solitare

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface

const val TABLE_COLOR = 0xFF0B5D34.toInt()

/** Draws cards. All sizes are for a 240-wide screen, multiplied by [unit]. */
class CardPainter(private val unit: Float) {
    val width = 32.4f * unit
    val height = 44 * unit
    private val radius = 3 * unit

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = unit }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textSize = 19 * unit
    }

    fun face(canvas: Canvas, card: Int, x: Float, y: Float, background: Int = Color.WHITE) {
        fill.color = background
        canvas.drawRoundRect(x, y, x + width, y + height, radius, radius, fill)
        line.color = Color.DKGRAY
        canvas.drawRoundRect(x, y, x + width, y + height, radius, radius, line)

        val color = if (isRed(card)) 0xFFD00000.toInt() else Color.BLACK
        val label = RANKS[rank(card)]
        text.color = color
        text.textScaleX = if (label.length > 1) 0.75f else 1f
        canvas.drawText(label, x + 1.5f * unit, y + 15 * unit, text)
        suit(canvas, suit(card), x + 25.5f * unit, y + 8.5f * unit, 12 * unit, color)
        suit(canvas, suit(card), x + width / 2, y + 31 * unit, 21 * unit, color)
    }

    fun back(canvas: Canvas, x: Float, y: Float) {
        fill.color = 0xFF1E4FA3.toInt()
        canvas.drawRoundRect(x, y, x + width, y + height, radius, radius, fill)
        line.color = Color.WHITE
        canvas.drawRoundRect(x, y, x + width, y + height, radius, radius, line)
    }

    /** An empty pile; [suit] is shown faintly when given. */
    fun slot(canvas: Canvas, x: Float, y: Float, suit: Int? = null) {
        fill.color = 0xFF084526.toInt()
        canvas.drawRoundRect(x, y, x + width, y + height, radius, radius, fill)
        line.color = SLOT_LINE
        canvas.drawRoundRect(x, y, x + width, y + height, radius, radius, line)
        if (suit != null) suit(canvas, suit, x + width / 2, y + height / 2, 20 * unit, SLOT_LINE)
    }

    // Paths, not text: Android may draw the suit characters as colour emoji.
    private fun suit(canvas: Canvas, suit: Int, cx: Float, cy: Float, size: Float, color: Int) {
        fill.color = color
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(size, size)
        canvas.drawPath(SUITS[suit], fill)
        canvas.restore()
    }

    private companion object {
        val SLOT_LINE = 0xFF6FA586.toInt()
        val RANKS = listOf("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K")

        // Each fits a 1x1 box centred on 0,0. Same order as the suits in Klondike.kt.
        val SUITS = listOf(
            Path().apply { // spade
                moveTo(0f, -.5f)
                cubicTo(.15f, -.25f, .5f, -.1f, .5f, .14f)
                cubicTo(.5f, .4f, .15f, .4f, .06f, .2f)
                lineTo(.18f, .5f); lineTo(-.18f, .5f); lineTo(-.06f, .2f)
                cubicTo(-.15f, .4f, -.5f, .4f, -.5f, .14f)
                cubicTo(-.5f, -.1f, -.15f, -.25f, 0f, -.5f)
                close()
            },
            Path().apply { // heart
                moveTo(0f, .5f)
                cubicTo(-.15f, .22f, -.5f, .05f, -.5f, -.2f)
                cubicTo(-.5f, -.52f, -.1f, -.55f, 0f, -.25f)
                cubicTo(.1f, -.55f, .5f, -.52f, .5f, -.2f)
                cubicTo(.5f, .05f, .15f, .22f, 0f, .5f)
                close()
            },
            Path().apply { // club
                addCircle(0f, -.26f, .24f, Path.Direction.CW)
                addCircle(-.26f, .1f, .24f, Path.Direction.CW)
                addCircle(.26f, .1f, .24f, Path.Direction.CW)
                addRect(-.1f, -.15f, .1f, .2f, Path.Direction.CW)
                moveTo(-.05f, .1f); lineTo(.05f, .1f); lineTo(.18f, .5f); lineTo(-.18f, .5f)
                close()
            },
            Path().apply { // diamond
                moveTo(0f, -.5f); lineTo(.4f, 0f); lineTo(0f, .5f); lineTo(-.4f, 0f)
                close()
            },
        )
    }
}
