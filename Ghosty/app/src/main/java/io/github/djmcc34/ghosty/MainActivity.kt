package io.github.djmcc34.ghosty

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.time.LocalTime

private const val TICK_MILLIS = 1000L
private const val AWAKE_AFTER_CARE_MILLIS = 10_000L
private const val GUESS_MILLIS = 5000L
private const val RESULT_MILLIS = 1500L

private const val LEFT = -1
private const val RIGHT = 1

private enum class Game { NOT_PLAYING, HIDING, FOUND }

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var ghostView: GhostView
    private lateinit var nameAndAge: TextView
    private lateinit var hungerBar: ProgressBar
    private lateinit var happinessBar: ProgressBar
    private lateinit var hint: TextView

    private lateinit var pet: Pet
    private var lastUpdate = 0L // when `pet` was last correct
    private var lastCare = 0L // caring for a sleeping ghost wakes it for a moment

    private var game = Game.NOT_PLAYING
    private var won = false
    private var itemToast: Toast? = null

    private val tick = object : Runnable {
        override fun run() {
            applyElapsedTime()
            showPet()
            handler.postDelayed(this, TICK_MILLIS)
        }
    }

    private val finishGame = Runnable {
        endGame()
        if (won) ghostView.somersault()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (loadPet() == null) {
            openEgg()
            return
        }
        setContentView(R.layout.activity_main)
        nameAndAge = findViewById(R.id.name_and_age)
        ghostView = findViewById(R.id.ghost)
        hungerBar = findViewById(R.id.hunger_bar)
        happinessBar = findViewById(R.id.happiness_bar)
        hint = findViewById(R.id.hint)
        hideSystemBars()
    }

    // The app is on screen: load the pet, already caught up on the time away.
    override fun onStart() {
        super.onStart()
        pet = loadPet()!! // onCreate() made sure there is one
        lastUpdate = System.currentTimeMillis()
        showKeyHints()
        tick.run()
        ghostView.startAnimating()
    }

    // The app is no longer on screen. No need to save: every change by the player is saved
    // right away, and loadPet() works out the rest from the time that has passed.
    override fun onStop() {
        handler.removeCallbacks(tick)
        endGame()
        ghostView.stopAnimating()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val action: () -> Unit = when (keyCode) {
            KeyEvent.KEYCODE_1 -> ::feed
            KeyEvent.KEYCODE_2 -> ::startGame
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_DPAD_LEFT -> { -> guess(LEFT) }
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_DPAD_RIGHT -> { -> guess(RIGHT) }
            KeyEvent.KEYCODE_3 -> ::enterDungeon
            KeyEvent.KEYCODE_5 -> ::changeItem
            KeyEvent.KEYCODE_8 -> ::openHall
            KeyEvent.KEYCODE_0 -> ::askForNewEgg
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> ::showMenu
            else -> return super.onKeyDown(keyCode, event)
        }
        if (event.repeatCount == 0) action() // holding the key counts once
        return true
    }

    private fun feed() {
        if (game != Game.NOT_PLAYING) return
        applyElapsedTime()
        if (pet.isFull) {
            ghostView.shakeHead()
        } else {
            pet = pet.feed()
            ghostView.eat()
        }
        finishCare()
    }

    private fun enterDungeon() {
        if (game != Game.NOT_PLAYING) return
        lastCare = System.currentTimeMillis()
        startActivity(Intent(this, DungeonActivity::class.java))
    }

    private fun openHall() {
        if (game != Game.NOT_PLAYING) return
        startActivity(Intent(this, HallActivity::class.java))
    }

    private fun changeItem() {
        if (game != Game.NOT_PLAYING || pet.items.isEmpty()) return
        applyElapsedTime()
        pet = pet.wearNext()
        finishCare()
        itemToast?.cancel() // so quick presses do not queue up
        itemToast = pet.wearing?.let {
            Toast.makeText(this, getString(R.string.wearing, it.label, it.effect), Toast.LENGTH_SHORT)
        }
        itemToast?.show()
    }

    // === Hide and seek ===

    private fun startGame() {
        if (game != Game.NOT_PLAYING) return
        game = Game.HIDING
        won = false
        ghostView.hideForGame()
        hint.setText(R.string.game_hint)
        handler.postDelayed(finishGame, GUESS_MILLIS) // no guess in time: no points
    }

    private fun guess(side: Int) {
        if (game != Game.HIDING) return
        game = Game.FOUND
        val actualSide = listOf(LEFT, RIGHT).random()
        won = side == actualSide
        ghostView.popUp(actualSide)
        hint.setText(if (won) R.string.game_won else R.string.game_lost)

        applyElapsedTime()
        pet = pet.play(won)
        finishCare()
        handler.removeCallbacks(finishGame)
        handler.postDelayed(finishGame, RESULT_MILLIS)
    }

    private fun endGame() {
        handler.removeCallbacks(finishGame)
        game = Game.NOT_PLAYING
        ghostView.endGame()
        showKeyHints()
    }

    private fun showKeyHints() =
        hint.setText(if (pet.items.isEmpty()) R.string.key_hints else R.string.wear_hint)

    private fun showMenu() {
        if (game != Game.NOT_PLAYING) return
        val items = arrayOf(getString(R.string.new_egg_yes), getString(R.string.help))
        AlertDialog.Builder(this).setItems(items) { _, item ->
            if (item == 0) askForNewEgg() else showHelp()
        }.show().listView.requestFocus()
    }

    private fun showHelp() {
        AlertDialog.Builder(this)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    // === New egg ===

    private fun askForNewEgg() {
        if (game != Game.NOT_PLAYING) return
        val dialog = AlertDialog.Builder(this)
            .setMessage(getString(R.string.new_egg_question, pet.name))
            .setPositiveButton(R.string.new_egg_yes) { _, _ ->
                applyElapsedTime()
                if (retirePet(pet)) openEgg()
            }
            .setNegativeButton(R.string.new_egg_no, null)
            .show()
        // Start on the safe answer, so pressing OK by accident keeps the ghost.
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun openEgg() {
        startActivity(Intent(this, HatchActivity::class.java))
        finish() // when called from onCreate(), this skips onStart() and onStop()
    }

    // === Keeping the pet up to date ===

    private fun finishCare() {
        lastCare = System.currentTimeMillis()
        savePet(pet)
        showPet()
    }

    private fun applyElapsedTime() {
        val now = System.currentTimeMillis()
        pet = pet.updated(from = lastUpdate, to = now)
        lastUpdate = now
    }

    private fun showPet() {
        val now = System.currentTimeMillis()
        val asleep = isNight(LocalTime.now().hour) && now - lastCare > AWAKE_AFTER_CARE_MILLIS
        ghostView.show(pet, pet.stage(now), asleep)
        nameAndAge.text = getString(R.string.name_and_age, pet.name, pet.ageInDays(now))
        hungerBar.progress = pet.hunger.toInt()
        happinessBar.progress = pet.happiness.toInt()
    }
}
