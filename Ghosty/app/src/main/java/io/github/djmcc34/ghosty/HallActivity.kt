package io.github.djmcc34.ghosty

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.widget.TextView

/** Shows the retired ghosts one at a time, newest first. */
class HallActivity : Activity() {

    private lateinit var ghostView: GhostView
    private lateinit var hall: List<SavedPet>
    private var index = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hall = loadHall().reversed()
        if (hall.isEmpty()) {
            setContentView(R.layout.activity_hall_empty)
            hideSystemBars()
            return
        }
        setContentView(R.layout.activity_hall)
        hideSystemBars()
        ghostView = findViewById(R.id.ghost)
        showGhost()
    }

    override fun onStart() {
        super.onStart()
        if (hall.isNotEmpty()) ghostView.startAnimating()
    }

    override fun onStop() {
        if (hall.isNotEmpty()) ghostView.stopAnimating()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (hall.isEmpty()) return super.onKeyDown(keyCode, event)
        val step = when (keyCode) {
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            else -> return super.onKeyDown(keyCode, event)
        }
        index = (index + step).mod(hall.size) // wraps around at both ends
        showGhost()
        return true
    }

    private fun showGhost() {
        val pet = hall[index].pet
        val retiredAt = hall[index].savedAt
        val stage = pet.stage(retiredAt)
        // At peace: always shown happy and solid, however it was feeling when it left.
        ghostView.show(pet.copy(hunger = 100f, happiness = 100f), stage)

        val kind = if (stage == Stage.ADULT) pet.personality().label else stage.label
        findViewById<TextView>(R.id.hall_title).text =
            getString(R.string.hall_title, index + 1, hall.size)
        findViewById<TextView>(R.id.hall_details).text =
            getString(R.string.hall_details, pet.name, kind, pet.ageInDays(retiredAt), pet.wins, pet.favorite.label)
    }
}
