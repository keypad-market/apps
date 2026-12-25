package io.github.djmcc34.chess

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs

/** Draws the pieces from shapes on a 100x100 grid. */
class Pieces {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    /** Overlapping shapes: outlining them all first and then filling them all merges them. */
    private val bodies = arrayOf(pawn(), knight(), bishop(), rook(), queen(), king())
    private val details = arrayOf(
        Path(),
        Path().apply { addCircle(44f, 33f, 2f, Path.Direction.CW) },
        lines(50, 32, 50, 54, 40, 42, 60, 42),
        lines(34, 45, 66, 45),
        lines(32, 63, 68, 63),
        lines(50, 44, 50, 62, 30, 64, 70, 64),
    )

    fun draw(canvas: Canvas, piece: Int, left: Float, top: Float, size: Float) {
        val edge = if (piece > 0) Color.BLACK else Color.WHITE
        val body = bodies[abs(piece) - 1]
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(size / 100, size / 100)
        line.color = edge
        line.strokeWidth = 11f
        canvas.drawPath(body, line)
        fill.color = if (piece > 0) Color.WHITE else Color.BLACK
        canvas.drawPath(body, fill)
        line.strokeWidth = 6f
        canvas.drawPath(details[abs(piece) - 1], line)
        canvas.restore()
    }

    private fun pawn() = Path().apply {
        circle(50, 32, 15)
        polygon(40, 44, 60, 44, 66, 74, 34, 74)
        base(24)
    }

    private fun knight() = Path().apply {
        moveTo(32f, 74f)
        quadTo(34f, 60f, 52f, 50f)
        lineTo(38f, 51f)
        lineTo(27f, 60f)
        lineTo(17f, 50f)
        lineTo(34f, 25f)
        lineTo(37f, 10f)
        lineTo(50f, 19f)
        quadTo(82f, 26f, 77f, 74f)
        close()
        base(22)
    }

    private fun bishop() = Path().apply {
        circle(50, 14, 6)
        addOval(32f, 19f, 68f, 66f, Path.Direction.CW)
        polygon(40, 58, 60, 58, 68, 74, 32, 74)
        base(22)
    }

    private fun rook() = Path().apply {
        polygon(
            23, 15, 36, 15, 36, 24, 44, 24, 44, 15, 56, 15, 56, 24, 64, 24, 64, 15, 77, 15,
            77, 36, 67, 44, 67, 74, 33, 74, 33, 44, 23, 36,
        )
        base(20)
    }

    private fun queen() = Path().apply {
        polygon(26, 74, 12, 30, 30, 50, 32, 20, 44, 46, 50, 15, 56, 46, 68, 20, 70, 50, 88, 30, 74, 74)
        circle(12, 28, 5)
        circle(32, 18, 5)
        circle(50, 13, 5)
        circle(68, 18, 5)
        circle(88, 28, 5)
        base(20)
    }

    private fun king() = Path().apply {
        addRect(45f, 6f, 55f, 40f, Path.Direction.CW)
        addRect(37f, 13f, 63f, 22f, Path.Direction.CW)
        moveTo(26f, 74f)
        quadTo(0f, 42f, 26f, 34f)
        quadTo(42f, 30f, 50f, 44f)
        quadTo(58f, 30f, 74f, 34f)
        quadTo(100f, 42f, 74f, 74f)
        close()
        base(20)
    }

    private fun Path.base(left: Int) =
        addRect(left.toFloat(), 74f, 100f - left, 88f, Path.Direction.CW)

    private fun Path.circle(x: Int, y: Int, r: Int) =
        addCircle(x.toFloat(), y.toFloat(), r.toFloat(), Path.Direction.CW)

    private fun Path.polygon(vararg xy: Int) {
        moveTo(xy[0].toFloat(), xy[1].toFloat())
        for (i in 2 until xy.size step 2) lineTo(xy[i].toFloat(), xy[i + 1].toFloat())
        close()
    }

    private fun lines(vararg xy: Int) = Path().apply {
        for (i in xy.indices step 4) {
            moveTo(xy[i].toFloat(), xy[i + 1].toFloat())
            lineTo(xy[i + 2].toFloat(), xy[i + 3].toFloat())
        }
    }
}
