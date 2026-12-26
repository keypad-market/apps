package io.github.djmcc34.shared

import android.app.AlertDialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.KeyEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView

/** With the screen sideways the phone is held with its keys on the right, so the arrows point somewhere else. */
fun turned(keyCode: Int, context: Context) = if (context.display?.rotation != Surface.ROTATION_90) keyCode else when (keyCode) {
    KeyEvent.KEYCODE_DPAD_UP -> KeyEvent.KEYCODE_DPAD_LEFT
    KeyEvent.KEYCODE_DPAD_LEFT -> KeyEvent.KEYCODE_DPAD_DOWN
    KeyEvent.KEYCODE_DPAD_DOWN -> KeyEvent.KEYCODE_DPAD_RIGHT
    KeyEvent.KEYCODE_DPAD_RIGHT -> KeyEvent.KEYCODE_DPAD_UP
    else -> keyCode
}

private fun AlertDialog.turnKeys() = setOnKeyListener { _, keyCode, event ->
    val meant = turned(keyCode, context)
    if (meant == keyCode) return@setOnKeyListener false
    val window = window ?: return@setOnKeyListener false
    if (!window.superDispatchKeyEvent(KeyEvent(event.action, meant)) && event.action == KeyEvent.ACTION_DOWN) {
        // Android would scroll and move the focus by the key that was really pressed.
        if (!onKeyDown(meant, KeyEvent(event.action, meant))) window.currentFocus?.focusSearch(when (meant) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            else -> View.FOCUS_RIGHT
        })?.requestFocus()
    }
    true
}

/** With a [message], that is shown above the choices instead of the title. */
fun choose(context: Context, title: String?, actions: List<Pair<String, () -> Unit>>, message: CharSequence? = null) {
    AlertDialog.Builder(context)
        .setTitle(title)
        .apply { if (message != null) setCustomTitle(TextView(context, null, 0, android.R.style.TextAppearance_Material_Subhead).apply {
            text = message
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, 0)
        }) }
        .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
        .show()
        .turnKeys()
}

fun tell(context: Context, message: CharSequence, title: String? = null) {
    val dialog = AlertDialog.Builder(context).setTitle(title).setMessage(message).setPositiveButton(R.string.ok, null).show()
    dialog.turnKeys()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
}

fun confirm(context: Context, message: String, action: () -> Unit) {
    AlertDialog.Builder(context)
        .setMessage(message)
        .setPositiveButton(R.string.yes) { _, _ -> action() }
        .setNegativeButton(R.string.no, null)
        .show()
        .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
}

/** Asks for at most [longest] characters. The first [selected] of [initial] are selected. */
fun ask(context: Context, title: String, initial: String, number: Boolean, longest: Int = if (number) 6 else 60, selected: Int = initial.length, onDone: (String) -> Unit) {
    val input = EditText(context).apply {
        inputType = if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
        filters = arrayOf(InputFilter.LengthFilter(longest))
        setText(initial)
        setSelection(0, selected.coerceAtMost(text.length)) // typing replaces this
        nextFocusDownId = android.R.id.button1 // OK rather than Cancel
    }
    val dialog = AlertDialog.Builder(context)
        .setTitle(title)
        .setView(input)
        .setPositiveButton(R.string.ok) { _, _ -> input.text.toString().trim().ifEmpty { null }?.let(onDone) }
        .setNegativeButton(R.string.cancel, null)
        .create()
    input.setOnKeyListener { _, keyCode, event ->
        if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) return@setOnKeyListener false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        true
    }
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    dialog.turnKeys()
}
