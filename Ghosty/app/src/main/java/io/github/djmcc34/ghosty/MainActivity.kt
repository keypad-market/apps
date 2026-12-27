package io.github.djmcc34.ghosty

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.style.BackgroundColorSpan
import android.view.KeyEvent
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.time.LocalTime

private const val TICK_MILLIS = 1000L
private const val AWAKE_AFTER_CARE_MILLIS = 10_000L
private const val GUESS_MILLIS = 5000L
private const val RESULT_MILLIS = 1500L

private const val SPEECH_MILLIS = 7000L
private const val QUESTION_MILLIS = 25_000L
private const val CHAT_MILLIS = 25_000L // between two things it says by itself
private const val SLEEP_TALK_MILLIS = 60_000L
private const val HELLO_AGAIN_MILLIS = 10 * 60_000L
private const val ASK_AGAIN_MILLIS = 15 * 60_000L

private const val LEFT = -1
private const val RIGHT = 1

private enum class Game { NOT_PLAYING, HIDING, FOUND }

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var ghostView: GhostView
    private lateinit var nameAndAge: TextView
    private lateinit var hungerBar: ProgressBar
    private lateinit var happinessBar: ProgressBar
    private lateinit var speech: TextView
    private lateinit var hint: TextView

    private lateinit var pet: Pet
    private var lastUpdate = 0L // when `pet` was last correct
    private var lastCare = 0L // caring for a sleeping ghost wakes it for a moment

    private var game = Game.NOT_PLAYING
    private var won = false
    private var itemToast: Toast? = null

    private val lines by lazy { parseLines(assets.open("lines.txt").bufferedReader().use { it.readText() }) }
    private val talk by lazy { getSharedPreferences("talk", MODE_PRIVATE) }
    private var answers = emptyList<Answer>() // not empty while a question is open
    private var chosen = 0
    private var lastHello = 0L

    private val hushRunnable = Runnable { hush() }

    private val chat = object : Runnable {
        override fun run() {
            if (game == Game.NOT_PLAYING && speech.visibility != View.VISIBLE) sayAnything()
            handler.postDelayed(this, if (isAsleep()) SLEEP_TALK_MILLIS else CHAT_MILLIS)
        }
    }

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
        speech = findViewById(R.id.speech)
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
        greet()
        handler.postDelayed(chat, CHAT_MILLIS)
    }

    // The app is no longer on screen. No need to save: every change by the player is saved
    // right away, and loadPet() works out the rest from the time that has passed.
    override fun onStop() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(chat)
        hush()
        endGame()
        ghostView.stopAnimating()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val action: () -> Unit = when (keyCode) {
            KeyEvent.KEYCODE_1 -> ::feed
            KeyEvent.KEYCODE_2 -> ::startGame
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_DPAD_LEFT -> { -> chooseSide(LEFT) }
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_DPAD_RIGHT -> { -> chooseSide(RIGHT) }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> ::answer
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
            finishCare()
            say(Situation.FULL)
        } else {
            // What it says depends on how hungry it was before.
            val meal = pet.nextMeal()
            val facts = facts() + if (meal == pet.favorite) setOf("favorite") else emptySet()
            pet = pet.feed()
            ghostView.eat()
            finishCare()
            say(Situation.FED, facts, meal = meal)
        }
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
        if (pet.wearing == null) hush() else say(Situation.WEAR)
    }

    // === Talking ===

    private fun facts() = pet.facts(System.currentTimeMillis(), LocalTime.now().hour)

    private fun recentLines() =
        talk.getString("recent", null)?.split(",")?.mapNotNull { it.toIntOrNull() } ?: emptyList()

    private fun greet() {
        val now = System.currentTimeMillis()
        val run = homecoming
        homecoming = null
        when {
            run != null -> say(run.situation, rooms = run.rooms)
            now - lastHello in 0 until HELLO_AGAIN_MILLIS -> return // only back from the hall
            isAsleep() -> say(Situation.SLEEP)
            else -> say(Situation.HELLO)
        }
        lastHello = now
    }

    private fun sayAnything() {
        val now = System.currentTimeMillis()
        when {
            isAsleep() -> say(Situation.SLEEP)
            now - talk.getLong("asked", 0) !in 0 until ASK_AGAIN_MILLIS -> {
                talk.edit().putLong("asked", now).apply()
                say(Situation.ASK)
            }
            else -> say(Situation.IDLE)
        }
    }

    private fun say(situation: Situation, facts: Set<String> = facts(), meal: Food? = null, rooms: Int = 0) {
        val recent = recentLines()
        val line = pickLine(lines, situation, facts, recent) ?: return
        talk.edit().putString("recent", remember(recent, line).joinToString(",")).apply()
        showSpeech(fill(line.text, pet.blanks(System.currentTimeMillis(), meal, rooms)), line.answers)
    }

    private fun showSpeech(text: String, newAnswers: List<Answer> = emptyList()) {
        hush()
        speech.text = text
        speech.visibility = View.VISIBLE
        answers = newAnswers
        chosen = 0
        if (answers.isNotEmpty()) showAnswers()
        handler.postDelayed(hushRunnable, if (answers.isEmpty()) SPEECH_MILLIS else QUESTION_MILLIS)
    }

    private fun hush() {
        handler.removeCallbacks(hushRunnable)
        speech.visibility = View.INVISIBLE
        if (answers.isEmpty()) return
        answers = emptyList()
        showKeyHints()
    }

    /** The choices take the place of the key hints, but those keys keep working. */
    private fun showAnswers() {
        val text = SpannableStringBuilder()
        answers.forEachIndexed { i, answer ->
            if (i > 0) text.append(" ")
            val from = text.length
            text.append("\u00A0${answer.label.replace(' ', '\u00A0')}\u00A0")
            if (i == chosen) text.setSpan(BackgroundColorSpan(getColor(R.color.choice_selected)), from, text.length, 0)
        }
        hint.text = text.append("\n").append(getString(R.string.answer_hint))
    }

    private fun answer() {
        if (answers.isEmpty()) return
        val answer = answers[chosen]
        applyElapsedTime()
        pet = pet.answered(answer.happiness)
        finishCare()
        showSpeech(fill(answer.reply, pet.blanks(System.currentTimeMillis())))
    }

    private fun chooseSide(side: Int) {
        if (answers.isEmpty()) return guess(side)
        chosen = (chosen + side).mod(answers.size)
        showAnswers()
    }

    // === Hide and seek ===

    private fun startGame() {
        if (game != Game.NOT_PLAYING) return
        hush()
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
        say(if (won) Situation.WON else Situation.LOST)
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

    private fun isAsleep() =
        isNight(LocalTime.now().hour) && System.currentTimeMillis() - lastCare > AWAKE_AFTER_CARE_MILLIS

    private fun showPet() {
        val now = System.currentTimeMillis()
        ghostView.show(pet, pet.stage(now), isAsleep())
        nameAndAge.text = getString(R.string.name_and_age, pet.name, pet.ageInDays(now))
        hungerBar.progress = pet.hunger.toInt()
        happinessBar.progress = pet.happiness.toInt()
    }
}
