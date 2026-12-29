package io.github.djmcc34.porthole

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** The arrow moved with the D-pad, drawn over the page. */
@SuppressLint("ViewConstructor")
class PointerView(context: Context) : View(context) {
    var atX = 0f
        private set
    var atY = 0f
        private set
    var arrowShown = true
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arrow = Path()

    fun moveTo(x: Float, y: Float) {
        atX = x
        atY = y
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (!arrowShown) return
        val unit = resources.displayMetrics.widthPixels / 240f
        arrow.rewind()
        arrow.moveTo(atX, atY)
        for ((dx, dy) in SHAPE) arrow.lineTo(atX + dx * unit, atY + dy * unit)
        arrow.close()
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(255, 214, 0)
        canvas.drawPath(arrow, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * unit
        paint.color = Color.BLACK
        canvas.drawPath(arrow, paint)
    }

    private companion object {
        val SHAPE = listOf(0 to 18, 5 to 14, 8 to 22, 12 to 20, 9 to 13, 15 to 12)
    }
}
