package io.github.djmcc34.beathopper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

const val CREAM = 0xFFFFF6E4.toInt()
const val GOLD = 0xFFFFC72C.toInt()
const val LEAF = 0xFF6FB83A.toInt()
const val RED = 0xFFE8433F.toInt()

/** What every piece of paper casts on whatever is behind it. */
const val SHADE = 0x381A0A20

/** Height of the bar at the top. */
const val HEADER = 24f

/** The papers of one section. The [ground] is always the darkest, so it is clear at a glance where the cube can run. */
class Paper(val skyTop: Int, val skyLow: Int, val hills: IntArray, val ground: Int)

private fun paper(vararg colors: Long) = colors.map { (0xFF000000 or it).toInt() }.let {
    Paper(it[0], it[1], intArrayOf(it[2], it[3], it[4]), it[5])
}

val PAPERS = listOf(
    paper(0xFFE3B8, 0xFFC9A0, 0xF7A88A, 0xE08A86, 0xA8648C, 0x4B2E5A), // dusk
    paper(0xCDEBE0, 0x9FD8CF, 0x7CC2BC, 0x4FA3A5, 0x2F7C88, 0x1F3F56), // lagoon
    paper(0xE6DDF8, 0xCFC0F0, 0xB3A1DE, 0x9482C8, 0x7565AE, 0x33285C), // lavender
    paper(0xD6EEFB, 0xA9D8F5, 0x86BFE6, 0x5E9FD0, 0x4380B4, 0x1E3358), // noon
    paper(0xF4F2C0, 0xD9E8A0, 0xB4D27C, 0x8CB868, 0x5F9660, 0x274436), // meadow
    paper(0xFBE6D4, 0xF6CFC0, 0xE8B49C, 0xD0917F, 0xA87266, 0x4A2C2E), // canyon
)

/** Units after which each row of hills repeats, how far it moves for each block, and the height of its picture. */
private val REPEAT = floatArrayOf(216f, 184f, 152f)
private val SPEED = floatArrayOf(1.5f, 3f, 5.5f)
private const val HILL = 50f

/** The sky and the hills, made once for a view of [wide] x [tall] units, because drawing curves every frame is slow. */
class Backdrop(private val wide: Float, private val tall: Float, private val ground: Float, scale: Float) {
    private val skies = PAPERS.map { LinearGradient(0f, HEADER, 0f, ground, it.skyTop, it.skyLow, Shader.TileMode.CLAMP) }
    private val sky = Paint()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val at = RectF()

    // Only the shapes are kept: such bitmaps are drawn in the color of the paint.
    private val hills = List(3) { row ->
        val turn = 2 * PI.toFloat() / REPEAT[row]
        stencil(REPEAT[row] + wide, HILL, scale) { path ->
            path.moveTo(0f, HILL)
            var x = 0f
            while (x < REPEAT[row] + wide + 4) {
                path.lineTo(x, HILL / 2 - 16 * sin(x * turn + row * 2) - 7 * sin(2 * x * turn + row))
                x += 4
            }
            path.lineTo(x, HILL)
        }
    }
    private val cloud = stencil(48f, 24f, scale) { path ->
        path.addCircle(11f, 14f, 9f, Path.Direction.CW)
        path.addCircle(23f, 11f, 11f, Path.Direction.CW)
        path.addCircle(36f, 14f, 9f, Path.Direction.CW)
        path.addRect(11f, 14f, 36f, 23f, Path.Direction.CW)
    }

    private fun stencil(width: Float, height: Float, scale: Float, draw: (Path) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(ceil(width * scale).toInt(), ceil(height * scale).toInt(), Bitmap.Config.ALPHA_8)
        Canvas(bitmap).apply { scale(scale, scale) }.drawPath(Path().also(draw), Paint(Paint.ANTI_ALIAS_FLAG))
        return bitmap
    }

    private fun stamp(canvas: Canvas, shape: Bitmap, left: Float, top: Float, width: Float, height: Float, color: Int) {
        at.set(left, top, left + width, top + height)
        fill.color = color
        canvas.drawBitmap(shape, null, at, fill)
    }

    /** [x] is how far the cube has come. Everything hops a little on the beat, when [pulse] is 1. */
    fun draw(canvas: Canvas, index: Int, x: Float, pulse: Float) {
        val paper = PAPERS[index]
        sky.shader = skies[index]
        canvas.drawRect(0f, 0f, wide, tall, sky)
        fill.color = 0x44FFFFFF
        canvas.drawCircle(wide * 0.75f, ground * 0.43f, 38 + pulse * 6, fill)
        fill.color = 0xFFFFFBEA.toInt()
        canvas.drawCircle(wide * 0.75f, ground * 0.43f, 30f, fill)
        for (i in 0..2) {
            val left = (i * (wide + 60) / 3 - x * 0.8f).mod(wide + 60) - 60
            val top = 38f + i * 23 % 40
            stamp(canvas, cloud, left + 2, top + 2, 48f, 24f, SHADE)
            stamp(canvas, cloud, left, top, 48f, 24f, 0xFFFFFFFF.toInt())
        }
        for (row in 0..2) {
            val left = -(x * SPEED[row]).mod(REPEAT[row])
            val top = ground - 92 + row * 30 - HILL / 2 - pulse * (row + 1) * 2
            stamp(canvas, hills[row], left - 3, top - 3, REPEAT[row] + wide, HILL, SHADE)
            stamp(canvas, hills[row], left, top, REPEAT[row] + wide, HILL, paper.hills[row])
            canvas.drawRect(0f, top + HILL - 1, wide, tall, fill)
        }
    }
}
