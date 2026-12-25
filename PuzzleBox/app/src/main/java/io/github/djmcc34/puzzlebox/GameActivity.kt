package io.github.djmcc34.puzzlebox

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.util.AtomicFile
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.widget.Toast
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

class GameActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("puzzles", Context.MODE_PRIVATE) }
    private val puzzle by lazy { Puzzle.entries[intent.getIntExtra("puzzle", 0)] }
    private lateinit var view: PuzzleView
    private var written: ByteArray? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = PuzzleView(this, puzzle)
        view.onChange = ::save
        setContentView(view)
        view.requestFocus()
        hideSoftKeyBar(this)
        val handle = Engine.open(view.board, puzzle.ordinal)
        val saved = try {
            saveFile(this, puzzle).readFully()
        } catch (_: IOException) {
            null
        }
        if (saved != null && Engine.load(handle, saved)) view.show(handle)
        else {
            Engine.close(handle)
            newPuzzle()
        }
    }

    private fun save() {
        val file = saveFile(this, puzzle)
        val saved = Engine.save(view.handle)
        // Moving the cursor changes nothing worth writing.
        if (saved.contentEquals(written)) return
        try {
            val out = file.startWrite()
            try {
                out.write(saved)
                file.finishWrite(out)
                written = saved
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (_: IOException) {
            Toast.makeText(this, R.string.not_saved, Toast.LENGTH_SHORT).show()
        }
    }

    /** Hard puzzles can take a while to make, so that happens on the side. */
    private fun newPuzzle() {
        view.close()
        view.busy = true
        view.invalidate()
        val size = prefs.getString("size_${puzzle.name}", null) ?: puzzle.start
        thread {
            val handle = Engine.open(view.board, puzzle.ordinal)
            Engine.create(handle, size)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread Engine.close(handle)
                view.show(handle)
                save()
            }
        }
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        val move = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> Engine.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> Engine.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> Engine.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> Engine.RIGHT
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> digitKey(code - KeyEvent.KEYCODE_0, puzzle.digits)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> Engine.SELECT
            KeyEvent.KEYCODE_STAR -> Engine.SELECT2
            KeyEvent.KEYCODE_POUND -> Engine.UNDO
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> {
                if (event.repeatCount == 0) showMenu()
                return true
            }
            else -> return super.onKeyDown(code, event)
        }
        if (view.busy || move == null) return true
        val arrow = move in Engine.UP..Engine.RIGHT
        // A held key repeats only for walking the cursor; in Inertia every step is a move.
        if (event.repeatCount > 0 && (!arrow || puzzle.digits == Digits.DIRECTIONS)) return true
        if (Engine.state(view.handle) and Engine.SOLVED != 0 && move == Engine.SELECT) newPuzzle()
        else view.press(move)
        return true
    }

    private fun showMenu() {
        if (view.busy) return
        val state = Engine.state(view.handle)
        val items = listOfNotNull(
            R.string.new_puzzle to { ifDone { newPuzzle() } },
            if (state and Engine.CAN_REDO != 0) R.string.redo to { view.press(Engine.REDO) } else null,
            R.string.size to ::chooseSize,
            R.string.how to { show(puzzle.title, getString(puzzle.help) + "\n\n" + getString(R.string.keys_help)) },
            if (state and Engine.CAN_UNDO != 0) R.string.restart to { Engine.restart(view.handle); view.changed() } else null,
            if (state and Engine.SOLVED == 0 && puzzle != Puzzle.PEGS) R.string.solve to ::solve else null,
            R.string.all to ::finish,
        )
        AlertDialog.Builder(this).setItems(items.map { getString(it.first) }.toTypedArray()) { _, at -> items[at].second() }.show()
    }

    private fun chooseSize() {
        val (w, h) = view.space()
        val all = Engine.presets(view.handle, SMALLEST_TILE, w, h)
        val codes = all.filterIndexed { i, _ -> i % 2 == 1 }
        val now = codes.indexOf(prefs.getString("size_${puzzle.name}", null) ?: puzzle.start)
        AlertDialog.Builder(this).setTitle(R.string.size)
            .setSingleChoiceItems(all.filterIndexed { i, _ -> i % 2 == 0 }.toTypedArray(), now) { dialog, at ->
                dialog.dismiss()
                ifDone {
                    prefs.edit().putString("size_${puzzle.name}", codes[at]).apply()
                    newPuzzle()
                }
            }.show()
    }

    /** Asks before a started puzzle is thrown away. */
    private fun ifDone(then: () -> Unit) {
        val state = Engine.state(view.handle)
        if (state and Engine.CAN_UNDO == 0 || state and Engine.SOLVED != 0) return then()
        val dialog = AlertDialog.Builder(this).setMessage(R.string.leave_question)
            .setPositiveButton(R.string.yes) { _, _ -> then() }.setNegativeButton(R.string.no, null).show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun solve() {
        val problem = Engine.solve(view.handle)
        if (problem != null) Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
        view.changed()
    }

    private fun show(title: Int, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton(R.string.ok, null).show()
    }

    override fun onDestroy() {
        view.close()
        super.onDestroy()
    }
}

fun saveFile(context: Context, puzzle: Puzzle) = AtomicFile(File(context.filesDir, "${puzzle.name}.save"))

/** TCL adds an empty soft-key bar to every window; it would cover 30 of the 320 pixels. */
fun hideSoftKeyBar(activity: Activity) {
    activity.window.insetsController?.hide(WindowInsets.Type.systemBars())
    val softKeys = activity.resources.getIdentifier("decor_menu_bar", "id", "android")
    activity.window.decorView.findViewById<View>(softKeys)?.visibility = View.GONE
}
