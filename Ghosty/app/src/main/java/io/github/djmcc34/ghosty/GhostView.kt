package io.github.djmcc34.ghosty

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

// The scene, measured in art pixels: candle on the left, ghost or egg in the middle, ball on the right.
private const val SCENE_WIDTH = 26
private const val SCENE_HEIGHT = 20
private const val GHOST_X = 5
private const val BALL_X = 21
private const val PROP_Y = 9
private const val Z_X = 21
private const val Z_Y = 9
private const val POP_UP_DISTANCE = 5
private const val TOMBSTONE_LEFT_X = 4
private const val TOMBSTONE_RIGHT_X = 14
private const val TOMBSTONE_Y = 11

private const val PROP_MILLIS = 1000L
private const val BOB_MILLIS = 1200L
private const val WOBBLE_MILLIS = 300L
private const val SHAKE_MILLIS = 500L

private const val IDLE_FRAME_MILLIS = 250L
private const val BLINK_EVERY_FRAMES = 15
private const val LOOK_EVERY_FRAMES = 8

/** Draws the ghost or its egg. It moves between startAnimating() and stopAnimating(). */
class GhostView(context: Context, attrs: AttributeSet) : View(context, attrs) {

    private val paint = Paint() // no anti-aliasing, so pixel edges stay sharp

    private var pet: Pet? = null // null while it is still an egg
    private var stage = Stage.BABY
    private var cracks = 0
    private var asleep = false

    private var frame = 0
    private var lookX = 0

    // Hide and seek. The side is -1 for left, 1 for right, and 0 while hidden.
    private var inGame = false
    private var popUpSide = 0

    // The candle or ball, shown for a moment.
    private var prop: List<String>? = null
    private var propX = 0

    private val hideProp = Runnable {
        prop = null
        invalidate()
    }

    // Moves the finished drawing, so onDraw() does not run on every frame.
    private val bobbing = ObjectAnimator.ofFloat(this, TRANSLATION_Y, -5f, 5f).apply {
        duration = BOB_MILLIS
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
    }

    // Blinking, looking around and the floating z.
    private val idle = object : Runnable {
        override fun run() {
            frame++
            if (frame % LOOK_EVERY_FRAMES == 0) lookX = listOf(-1, 0, 0, 1).random()
            invalidate()
            postDelayed(this, IDLE_FRAME_MILLIS)
        }
    }

    fun startAnimating() {
        bobbing.start()
        idle.run()
    }

    fun stopAnimating() {
        bobbing.cancel()
        removeCallbacks(idle)
    }

    fun show(newPet: Pet, newStage: Stage, isAsleep: Boolean = false) {
        pet = newPet
        stage = newStage
        asleep = isAsleep
        invalidate() // asks Android to call onDraw()
    }

    fun showEgg(newCracks: Int) {
        cracks = newCracks
        invalidate()
    }

    fun wobble() {
        ObjectAnimator.ofFloat(this, ROTATION, 0f, -10f, 10f, 0f).setDuration(WOBBLE_MILLIS).start()
    }

    fun shakeHead() {
        ObjectAnimator.ofFloat(this, TRANSLATION_X, 0f, -12f, 12f, -12f, 12f, 0f)
            .setDuration(SHAKE_MILLIS).start()
    }

    fun eat() = showProp(CANDLE_SPRITE, x = 0)

    /** A somersault that carries the ball around with it. */
    fun somersault() {
        showProp(BALL_SPRITE, BALL_X)
        rotation = 0f
        animate().rotation(360f).duration = PROP_MILLIS
    }

    fun hideForGame() {
        inGame = true
        popUpSide = 0
        invalidate()
    }

    fun popUp(side: Int) {
        popUpSide = side
        invalidate()
    }

    fun endGame() {
        inGame = false
        popUpSide = 0
        invalidate()
    }

    private fun showProp(newProp: List<String>, x: Int) {
        prop = newProp
        propX = x
        invalidate()
        removeCallbacks(hideProp)
        postDelayed(hideProp, PROP_MILLIS)
    }

    override fun onDraw(canvas: Canvas) {
        // A whole-number scale makes every art pixel exactly the same size.
        val scale = minOf(width / SCENE_WIDTH, height / SCENE_HEIGHT)
        canvas.translate(
            ((width - SCENE_WIDTH * scale) / 2).toFloat(),
            ((height - SCENE_HEIGHT * scale) / 2).toFloat(),
        )

        val pet = pet
        if (pet == null) {
            canvas.drawSprite(paint, eggSprite(cracks), GHOST_X, 0, scale)
            return
        }
        if (inGame) {
            // The ghost takes its tombstone's place, or the stone would show through a faded ghost.
            if (popUpSide != -1) canvas.drawSprite(paint, TOMBSTONE_SPRITE, TOMBSTONE_LEFT_X, TOMBSTONE_Y, scale)
            if (popUpSide != 1) canvas.drawSprite(paint, TOMBSTONE_SPRITE, TOMBSTONE_RIGHT_X, TOMBSTONE_Y, scale)
            if (popUpSide == 0) return // still hiding
        }

        val ghost = ghostSprite(
            pet,
            stage,
            lookX = if (asleep) 0 else lookX,
            eyesClosed = frame % BLINK_EVERY_FRAMES == 0,
            asleep = asleep,
        )
        canvas.drawSprite(paint, ghost, GHOST_X + popUpSide * POP_UP_DISTANCE, 0, scale, pet.color, pet.alpha)
        if (asleep) canvas.drawSprite(paint, Z_SPRITE, Z_X, Z_Y - frame / 2 % 8, scale) // floats up
        prop?.let { canvas.drawSprite(paint, it, propX, PROP_Y, scale) }
    }
}
