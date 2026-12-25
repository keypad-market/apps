package io.github.djmcc34.freedoom

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

private const val REFRESH_MS = 200L

/** The status bar under the upright picture: health, armor, ammo, keys and level, big enough to read. */
class StatusView(context: Context) : View(context) {
    private val stats = IntArray(12)
    private val fill = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val labels = listOf(R.string.health, R.string.armor, R.string.ammo).map { context.getString(it) }
    private val keyColors = intArrayOf(Color.parseColor("#4D8BFF"), Color.parseColor("#FFD600"), Color.parseColor("#FF4B3E"))
    private val keyLetters = context.getString(R.string.key_letters)
    private val hints = listOf(R.string.hint1, R.string.hint2).map { context.getString(it) }
    private val refresh = object : Runnable {
        override fun run() {
            Engine.stats(stats)
            invalidate()
            postDelayed(this, REFRESH_MS)
        }
    }

    fun resume() {
        removeCallbacks(refresh)
        refresh.run()
    }

    fun pause() = removeCallbacks(refresh)

    fun mapOpen(): Boolean {
        Engine.stats(stats)
        return stats[11] != 0
    }

    override fun onDraw(canvas: Canvas) {
        val unit = width / 240f
        canvas.drawColor(Color.BLACK)
        val inLevel = stats[5] != 0
        for (i in 0 until 3) {
            val left = (2 + i * 79) * unit
            fill.color = Color.parseColor("#33302C")
            canvas.drawRect(left, 3 * unit, left + 77 * unit, 58 * unit, fill)
            val middle = left + 38 * unit
            write(canvas, labels[i], middle, 14 * unit, 14 * unit, Color.LTGRAY)
            val value = if (!inLevel || stats[i] < 0) "–" else stats[i].toString()
            // Low health is boxed as well as red.
            val low = i == 0 && inLevel && stats[0] <= 25
            if (low) {
                fill.color = Color.parseColor("#D50000")
                canvas.drawRect(left, 24 * unit, left + 77 * unit, 58 * unit, fill)
            }
            write(canvas, value, middle, 41 * unit, 30 * unit, Color.WHITE)
        }
        if (inLevel) {
            write(canvas, if (stats[6] == 0) "MAP%02d".format(stats[7]) else "E%dM%d".format(stats[6], stats[7]), 40 * unit, 74 * unit, 18 * unit, Color.WHITE)
            for (k in 0 until 3) if (stats[3] shr k and 1 != 0) {
                val left = (92 + k * 48) * unit
                fill.color = keyColors[k]
                canvas.drawRect(left, 63 * unit, left + 42 * unit, 85 * unit, fill)
                write(canvas, "${keyLetters[k]} key", left + 21 * unit, 74 * unit, 13 * unit, Color.BLACK)
            }
        }
        for ((i, hint) in hints.withIndex()) write(canvas, hint, width / 2f, (101 + i * 20) * unit, 14 * unit, Color.LTGRAY)
    }

    private fun write(canvas: Canvas, s: String, x: Float, centerY: Float, size: Float, color: Int) {
        text.textAlign = Paint.Align.CENTER
        text.textSize = size
        text.color = color
        canvas.drawText(s, x, centerY + size * 0.36f, text)
    }
}
