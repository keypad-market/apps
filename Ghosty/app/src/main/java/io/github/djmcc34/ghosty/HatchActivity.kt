package io.github.djmcc34.ghosty

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText

private const val PRESSES_TO_HATCH = 3

/** Crack the egg, then choose the new ghost's color, gender and name. */
class HatchActivity : Activity() {

    private lateinit var ghostView: GhostView
    private lateinit var colorButton: Button
    private lateinit var genderButton: Button
    private lateinit var nameInput: EditText

    private var cracks = 0
    private var newPet = Pet(name = "", GhostColor.WHITE, Gender.GIRL, System.currentTimeMillis())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hatch)
        ghostView = findViewById(R.id.ghost)
        colorButton = findViewById(R.id.color_button)
        genderButton = findViewById(R.id.gender_button)
        nameInput = findViewById(R.id.name_input)

        // Each press moves on to the next choice, and wraps around at the end.
        colorButton.setOnClickListener {
            val next = (newPet.color.ordinal + 1) % GhostColor.entries.size
            newPet = newPet.copy(color = GhostColor.entries[next])
            showChoices()
        }
        genderButton.setOnClickListener {
            val next = (newPet.gender.ordinal + 1) % Gender.entries.size
            newPet = newPet.copy(gender = Gender.entries[next])
            showChoices()
        }
        findViewById<Button>(R.id.done_button).setOnClickListener { finishHatching() }
    }

    override fun onStart() {
        super.onStart()
        ghostView.startAnimating()
    }

    override fun onStop() {
        ghostView.stopAnimating()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val isHatchKey = keyCode == KeyEvent.KEYCODE_5 || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
        if (!isHatchKey || cracks >= PRESSES_TO_HATCH) return super.onKeyDown(keyCode, event)
        if (event.repeatCount > 0) return true

        cracks++
        if (cracks < PRESSES_TO_HATCH) {
            ghostView.showEgg(cracks)
            ghostView.wobble()
        } else {
            findViewById<View>(R.id.egg_hint).visibility = View.GONE
            findViewById<View>(R.id.choices).visibility = View.VISIBLE
            colorButton.requestFocus()
            showChoices()
        }
        return true
    }

    private fun showChoices() {
        ghostView.show(newPet, Stage.BABY)
        colorButton.text = getString(R.string.color_choice, newPet.color.label)
        genderButton.text = getString(R.string.gender_choice, newPet.gender.label)
    }

    private fun finishHatching() {
        val name = nameInput.text.toString().trim().replaceFirstChar { it.uppercase() }
        if (name.isEmpty()) {
            nameInput.requestFocus()
            nameInput.error = getString(R.string.name_missing)
            return
        }
        savePet(newPet.copy(name = name, bornAt = System.currentTimeMillis()))
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
