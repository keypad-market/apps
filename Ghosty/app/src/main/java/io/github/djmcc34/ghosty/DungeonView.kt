package io.github.djmcc34.ghosty

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View

// The scene, measured in art pixels: ghost on the left, enemy on the right, dice above it.
private const val SCENE_WIDTH = 32
private const val SCENE_HEIGHT = 21
private const val ENEMY_X = 17
private const val GHOST_DIE_X = 16
private const val ENEMY_DIE_X = 25

private const val FRAME_MILLIS = 100L
private const val ROLL_FRAMES = 7
private const val FLASH_FRAMES = 6

/** Draws the ghost, the enemy and the dice. It moves between startAnimating() and stopAnimating(). */
class DungeonView(context: Context, attrs: AttributeSet) : View(context, attrs) {

    private val paint = Paint()
    private var pet: Pet? = null
    private var enemy: Enemy? = null
    var isSplit = false // the slime, after it splits in two

    // A die is null when it is not used this turn.
    private var ghostDie: Int? = null
    private var enemyDie: Int? = null

    private var frame = 0
    private var ghostFlash = 0
    private var enemyFlash = 0

    private val animation = object : Runnable {
        override fun run() {
            frame++
            if (ghostFlash > 0) ghostFlash--
            if (enemyFlash > 0) enemyFlash--
            invalidate()
            postDelayed(this, FRAME_MILLIS)
        }
    }

    fun startAnimating() = animation.run()

    fun stopAnimating() {
        removeCallbacks(animation)
    }

    fun show(newPet: Pet, newEnemy: Enemy?) {
        pet = newPet
        enemy = newEnemy
        isSplit = false
        ghostDie = null
        enemyDie = null
        invalidate()
    }

    /** Tumbles the dice, stops on the given rolls, then calls onDone. */
    fun roll(ghostRoll: Int?, enemyRoll: Int?, onDone: () -> Unit) {
        var framesLeft = ROLL_FRAMES
        val tumble = object : Runnable {
            override fun run() {
                framesLeft--
                val stopped = framesLeft == 0
                ghostDie = ghostRoll?.let { if (stopped) it else (1..6).random() }
                enemyDie = enemyRoll?.let { if (stopped) it else (1..6).random() }
                invalidate()
                if (stopped) onDone() else postDelayed(this, FRAME_MILLIS)
            }
        }
        tumble.run()
    }

    fun flashGhost() {
        ghostFlash = FLASH_FRAMES
    }

    fun flashEnemy() {
        enemyFlash = FLASH_FRAMES
    }

    override fun onDraw(canvas: Canvas) {
        val pet = pet ?: return
        val scale = minOf(width / SCENE_WIDTH, height / SCENE_HEIGHT)
        canvas.translate(
            ((width - SCENE_WIDTH * scale) / 2).toFloat(),
            ((height - SCENE_HEIGHT * scale) / 2).toFloat(),
        )
        val step = frame / 5 % 2 // the two take turns to hop

        if (ghostFlash % 2 == 0) {
            val ghost = ghostSprite(pet, pet.stage(System.currentTimeMillis()))
            canvas.drawSprite(paint, ghost, 0, step, scale, pet.color, pet.alpha)
        }
        val enemy = enemy
        if (enemy != null && enemyFlash % 2 == 0) {
            val sprite = enemySprite(enemy, isSplit)
            canvas.drawSprite(paint, sprite, ENEMY_X, SCENE_HEIGHT - sprite.size - step, scale)
        }
        ghostDie?.let { canvas.drawSprite(paint, dieSprite(it, 'I'), GHOST_DIE_X, 0, scale) }
        enemyDie?.let { canvas.drawSprite(paint, dieSprite(it, 'J'), ENEMY_DIE_X, 0, scale) }
    }
}
