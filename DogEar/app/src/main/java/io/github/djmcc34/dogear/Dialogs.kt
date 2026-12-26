package io.github.djmcc34.dogear

import android.app.AlertDialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.KeyEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.EditText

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

fun choose(context: Context, title: String?, actions: List<Pair<String, () -> Unit>>) {
    AlertDialog.Builder(context)
        .setTitle(title)
        .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
        .show()
        .turnKeys()
}

fun chooseEncoding(context: Context, onChosen: (String) -> Unit) = choose(
    context, context.getString(R.string.encoding),
    (listOf(context.getString(R.string.encoding_auto) to "") + ENCODINGS.map { it.replace("windows", "Windows") to it })
        .map { (name, encoding) -> name to { onChosen(encoding) } },
)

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

fun ask(context: Context, title: String, initial: String, number: Boolean, onDone: (String) -> Unit) {
    val input = EditText(context).apply {
        inputType = if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
        filters = arrayOf(InputFilter.LengthFilter(if (number) 6 else 60))
        setText(initial)
        selectAll()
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
