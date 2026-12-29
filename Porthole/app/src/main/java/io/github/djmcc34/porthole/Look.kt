package io.github.djmcc34.porthole

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/** The colours and shapes of a plain, light browser: the look of Chromium, drawn here. */
object Look {
    val PAGE = Color.WHITE
    val PILL = Color.rgb(241, 243, 244)
    val PILL_CHOSEN = Color.rgb(210, 227, 252)
    val INK = Color.rgb(32, 33, 36)
    val FAINT = Color.rgb(95, 99, 104)
    val BLUE = Color.rgb(26, 115, 232)

    fun rounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }
}

/** A coloured disc with a letter, to tell the rows apart at a glance. */
class Disc(private val letter: String, private val size: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    init {
        setBounds(0, 0, size, size)
    }

    override fun draw(canvas: Canvas) {
        val middle = size / 2f
        paint.color = Color.HSVToColor(floatArrayOf((letter.hashCode() * 47 % 360).toFloat(), 0.55f, 0.7f))
        canvas.drawCircle(middle, middle, middle, paint)
        paint.color = Color.WHITE
        paint.textSize = size * 0.6f
        canvas.drawText(letter, middle, middle - (paint.ascent() + paint.descent()) / 2, paint)
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
