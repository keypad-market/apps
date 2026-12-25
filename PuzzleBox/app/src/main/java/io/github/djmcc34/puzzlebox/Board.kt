package io.github.djmcc34.puzzlebox

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface

private const val CENTER_VERTICALLY = 0x100
private const val CENTER = 1
private const val RIGHT = 2

/** The picture the engine draws on. It only redraws what changed, so the picture is kept. */
class Board {
    var picture: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        private set
    var message = ""
        private set
    private var canvas = Canvas(picture)
    private val fill = Paint()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val smooth = Paint(Paint.ANTI_ALIAS_FLAG)
    private val font = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val parts = HashMap<Int, Bitmap>()

    fun resize(w: Int, h: Int) {
        picture = Bitmap.createBitmap(maxOf(1, w), maxOf(1, h), Bitmap.Config.ARGB_8888)
        canvas = Canvas(picture)
    }

    // The engine calls everything below, by name.

    fun status(text: String) {
        message = text
    }

    fun rect(x: Int, y: Int, w: Int, h: Int, color: Int) {
        fill.color = color
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), fill)
    }

    fun line(thickness: Float, x1: Float, y1: Float, x2: Float, y2: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = maxOf(1f, thickness)
        canvas.drawLine(x1 + 0.5f, y1 + 0.5f, x2 + 0.5f, y2 + 0.5f, stroke)
    }

    fun polygon(thickness: Float, points: IntArray, inside: Int, outline: Int) {
        val path = Path()
        for (i in points.indices step 2) {
            val x = points[i] + 0.5f
            val y = points[i + 1] + 0.5f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        if (inside != 0) {
            smooth.color = inside
            canvas.drawPath(path, smooth)
        }
        stroke.color = outline
        stroke.strokeWidth = maxOf(1f, thickness)
        canvas.drawPath(path, stroke)
    }

    fun circle(thickness: Float, x: Float, y: Float, radius: Float, inside: Int, outline: Int) {
        if (inside != 0) {
            smooth.color = inside
            canvas.drawCircle(x + 0.5f, y + 0.5f, radius, smooth)
        }
        stroke.color = outline
        stroke.strokeWidth = maxOf(1f, thickness)
        canvas.drawCircle(x + 0.5f, y + 0.5f, radius, stroke)
    }

    fun text(x: Int, y: Int, size: Int, align: Int, color: Int, text: String) {
        font.color = color
        font.textSize = size.toFloat()
        font.textAlign = when (align and 3) {
            CENTER -> Paint.Align.CENTER
            RIGHT -> Paint.Align.RIGHT
            else -> Paint.Align.LEFT
        }
        val down = if (align and CENTER_VERTICALLY != 0) -(font.ascent() + font.descent()) / 2 else 0f
        canvas.drawText(text, x.toFloat(), y + down, font)
    }

    fun clip(x: Int, y: Int, w: Int, h: Int) {
        canvas.save()
        canvas.clipRect(x, y, x + w, y + h)
    }

    fun unclip() = canvas.restore()

    fun savePart(id: Int, x: Int, y: Int, w: Int, h: Int) {
        val part = parts.getOrPut(id) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
        Canvas(part).drawBitmap(picture, Rect(x, y, x + w, y + h), Rect(0, 0, w, h), null)
    }

    fun loadPart(id: Int, x: Int, y: Int) {
        parts[id]?.let { canvas.drawBitmap(it, x.toFloat(), y.toFloat(), null) }
    }

    fun freePart(id: Int) {
        parts.remove(id)
    }
}
