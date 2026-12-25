package io.github.djmcc34.solitare

import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.random.Random

/** One bouncing card. Speeds are per frame; [floor] is the lowest y it can reach. */
class Flight(var x: Float, var y: Float, private val vx: Float, private val gravity: Float, private val floor: Float) {
    private var vy = 0f

    fun step() {
        vy += gravity
        x += vx
        y += vy
        if (y >= floor) {
            y = floor
            vy *= -0.8f
        }
    }
}

/**
 * The win animation. Cards are drawn onto one bitmap that is never cleared, so they leave trails.
 * Call [step] once per frame and [release] when done.
 */
class WinCascade(
    private val screenWidth: Int,
    screenHeight: Int,
    private val painter: CardPainter,
    private val unit: Float,
    private val foundationX: (suit: Int) -> Float,
    private val foundationY: Float,
    drawBoard: (Canvas) -> Unit,
) {
    private val bitmap = Bitmap.createBitmap(screenWidth, screenHeight, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val floor = screenHeight - painter.height
    private var launched = 0
    private var card = 0
    private var flight: Flight? = null

    init {
        drawBoard(canvas)
        // Already there after a real win; needed for the debug key.
        for (s in 0..3) painter.face(canvas, s * 13 + KING, foundationX(s), foundationY)
    }

    /** Advances one frame; false once the last card has left the screen. */
    fun step(): Boolean {
        val f = flight ?: launch() ?: return false
        painter.face(canvas, card, f.x, f.y)
        f.step()
        if (f.x > screenWidth || f.x < -painter.width) flight = null
        return true
    }

    private fun launch(): Flight? {
        if (launched == 52) return null
        val suit = launched % 4
        val rank = KING - launched / 4
        launched++
        card = suit * 13 + rank
        val x = foundationX(suit)
        if (rank > 0) painter.face(canvas, card - 1, x, foundationY) else painter.slot(canvas, x, foundationY, suit)
        // Mostly leftwards: the foundations are on the right, so those cards cross more of the screen.
        val direction = if (Random.nextInt(4) == 0) 1 else -1
        val speed = direction * (1.2f + Random.nextFloat() * 3.3f) * unit
        return Flight(x, foundationY, speed, 0.4f * unit, floor).also { flight = it }
    }

    fun draw(target: Canvas) = target.drawBitmap(bitmap, 0f, 0f, null)

    fun release() = bitmap.recycle()
}
