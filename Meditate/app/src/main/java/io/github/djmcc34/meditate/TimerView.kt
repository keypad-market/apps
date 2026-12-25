package io.github.djmcc34.meditate

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val BACKGROUND = Color.parseColor("#0B1416")
private val SELECTED = Color.parseColor("#8FD3C8")
private val DIM = Color.parseColor("#9DB0B3")
private val RUNNING = Color.parseColor("#6E9A94")
private val PRESETS = listOf(5, 10, 15, 20)
private val INTERVALS = listOf(0, 1, 2, 3, 5, 10)
private const val MAX_MINUTES = 180

/** Picks a length and shows the countdown. The bells themselves are [BellReceiver]'s job. */
class TimerView(private val activity: Activity) : View(activity) {
    private val store = Store(activity)
    private val tick = Runnable { refresh() }
    private var onScreen = false

    /** The bell changes the session while the screen may be showing it. */
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    fun resume() {
        onScreen = true
        store.prefs.registerOnSharedPreferenceChangeListener(changed)
        // Force stopping an app cancels its alarms, so set the next bell again.
        BellReceiver.schedule(activity, store.session)
        refresh()
    }

    fun pause() {
        onScreen = false
        store.prefs.unregisterOnSharedPreferenceChangeListener(changed)
        removeCallbacks(tick)
    }

    private fun refresh() {
        invalidate()
        removeCallbacks(tick)
        val session = store.session
        val running = session?.running == true
        val window = activity.window
        val brightness = if (running) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window.attributes.screenBrightness != brightness) {
            window.attributes = window.attributes.apply { screenBrightness = brightness }
        }
        if (onScreen && running) {
            postDelayed(tick, session!!.remaining(SystemClock.elapsedRealtime()) % 1000 + 1)
        }
    }

    private fun minutes(choice: Int) = PRESETS.getOrNull(choice) ?: store.custom

    // This phone's Android has no predictive back; the key is the only way it reports Back.
    @SuppressLint("GestureBackNavigation")
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        val session = store.session
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (session == null) choose(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (session == null) choose(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (session == null) adjust(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (session == null) adjust(1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) startOrPause(session)
            KeyEvent.KEYCODE_BACK -> {
                if (session == null) return super.onKeyDown(keyCode, event)
                if (first) confirmEnd()
            }
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU ->
                if (first) if (session == null) showMenu() else showSessionMenu(session)
            else -> return super.onKeyDown(keyCode, event)
        }
        refresh()
        return true
    }

    private fun choose(by: Int) {
        store.choice = Math.floorMod(store.choice + by, PRESETS.size + 1)
    }

    private fun adjust(by: Int) {
        if (store.choice == PRESETS.size) store.custom = (store.custom + by).coerceIn(1, MAX_MINUTES)
    }

    private fun startOrPause(current: Session?) {
        val now = SystemClock.elapsedRealtime()
        val session = current ?: Session(minutes(store.choice) * 60_000L, store.intervalMinutes * 60_000L)
        if (session.running) {
            // The end bell is already on its way.
            if (session.remaining(now) == 0L) return
            session.pause(now)
        } else {
            session.resume(now)
        }
        store.session = session
        BellReceiver.schedule(activity, session)
        if (current == null) BellReceiver.ring(activity, Bell.END)
    }

    private fun confirmEnd() {
        AlertDialog.Builder(activity)
            .setMessage(R.string.confirm_end)
            .setPositiveButton(R.string.yes) { _, _ ->
                // Null if it finished while this was open.
                store.session?.let { store.finish(it.elapsed(SystemClock.elapsedRealtime())) }
                BellReceiver.schedule(activity, null)
                refresh()
            }
            .setNegativeButton(R.string.no, null)
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    /** Pauses first; "Resume" or OK afterwards carries on. */
    private fun showSessionMenu(session: Session) {
        if (session.running) startOrPause(session)
        val items = arrayOf(R.string.resume_session, R.string.end_session, R.string.help).map { activity.getString(it) }
        AlertDialog.Builder(activity).setItems(items.toTypedArray()) { _, item ->
            when (item) {
                0 -> store.session?.let { if (!it.running) startOrPause(it) }
                1 -> confirmEnd()
                2 -> showHelp()
            }
            refresh()
        }.show().listView.requestFocus()
    }

    private fun showHelp() {
        AlertDialog.Builder(activity)
            .setMessage(R.string.help_text)
            .setPositiveButton(R.string.ok, null)
            .show()
            .getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
    }

    private fun showMenu() {
        val items = arrayOf(R.string.interval, R.string.sound, R.string.history, R.string.help).map { activity.getString(it) }
        AlertDialog.Builder(activity).setItems(items.toTypedArray()) { _, item ->
            when (item) {
                0 -> pick(R.string.interval, INTERVALS.map(::intervalName), INTERVALS.indexOf(store.intervalMinutes)) {
                    store.intervalMinutes = INTERVALS[it]
                }
                1 -> pick(R.string.sound, listOf(R.string.off, R.string.soft, R.string.loud).map { activity.getString(it) }, store.sound) {
                    store.sound = it
                    BellReceiver.ring(activity, Bell.END)
                }
                2 -> showHistory()
                3 -> showHelp()
            }
        }.show()
    }

    private fun intervalName(minutes: Int) =
        if (minutes == 0) activity.getString(R.string.off) else activity.getString(R.string.every, minutes)

    private fun pick(title: Int, names: List<String>, current: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setSingleChoiceItems(names.toTypedArray(), current) { dialog, item ->
                onPick(item)
                dialog.dismiss()
            }
            .show()
    }

    private fun showHistory() {
        val log = store.log
        val format = DateTimeFormatter.ofPattern("EEE d MMM")
        val rows = log.reversed().map {
            "${LocalDate.ofEpochDay(it.day).format(format)}  ${activity.getString(R.string.minutes, it.minutes)}"
        }.ifEmpty { listOf(activity.getString(R.string.no_sessions)) }
        AlertDialog.Builder(activity).setTitle(totals(log)).setItems(rows.toTypedArray(), null).show()
    }

    private fun totals(log: List<Sitting>) =
        activity.getString(R.string.totals, log.sumOf { it.minutes }, streak(log, LocalDate.now().toEpochDay()))

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val session = store.session
        if (session == null) drawChoices(canvas) else drawCountdown(canvas, session)
    }

    private fun drawChoices(canvas: Canvas) {
        val row = height * 0.135f
        val top = height * 0.12f
        text.typeface = Typeface.DEFAULT
        text.color = DIM
        text.textSize = height * 0.05f
        drawCentered(canvas, totals(store.log), width / 2f, top / 2)
        for (i in 0..PRESETS.size) {
            val y = top + (i + 0.5f) * row
            val selected = i == store.choice
            if (selected) {
                fill.color = SELECTED
                canvas.drawRect(width * 0.05f, y - row * 0.46f, width * 0.95f, y + row * 0.46f, fill)
            }
            text.color = if (selected) Color.BLACK else Color.WHITE
            text.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            text.textSize = row * 0.56f
            val name = if (i == PRESETS.size) R.string.custom else R.string.minutes
            drawCentered(canvas, activity.getString(name, minutes(i)), width / 2f, y)
        }
        if (store.choice == PRESETS.size) {
            text.typeface = Typeface.DEFAULT
            text.color = DIM
            text.textSize = height * 0.05f
            drawCentered(canvas, activity.getString(R.string.custom_hint), width / 2f, top + row * 5.35f)
        }
        drawFooter(canvas, Color.WHITE, R.string.menu, R.string.start)
    }

    private fun drawCountdown(canvas: Canvas, session: Session) {
        val seconds = (session.remaining(SystemClock.elapsedRealtime()) + 999) / 1000
        val color = if (session.running) RUNNING else Color.WHITE
        text.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        text.color = color
        val time = "%d:%02d".format(seconds / 60, seconds % 60)
        text.textSize = height * 0.3f
        text.textSize *= minOf(1f, width * 0.9f / text.measureText(time))
        drawCentered(canvas, time, width / 2f, height * 0.42f)
        if (!session.running) {
            text.textSize = height * 0.07f
            drawCentered(canvas, activity.getString(R.string.paused), width / 2f, height * 0.64f)
        }
        drawFooter(canvas, color, R.string.menu, if (session.running) R.string.pause else R.string.resume)
    }

    private fun drawFooter(canvas: Canvas, color: Int, left: Int, right: Int) {
        val pad = width * 0.03f
        val y = height * 0.955f
        text.typeface = Typeface.DEFAULT_BOLD
        text.color = color
        text.textSize = height * 0.054f
        text.textAlign = Paint.Align.LEFT
        drawCentered(canvas, activity.getString(left), pad, y)
        text.textAlign = Paint.Align.RIGHT
        drawCentered(canvas, activity.getString(right), width - pad, y)
        text.textAlign = Paint.Align.CENTER
    }

    private fun drawCentered(canvas: Canvas, s: String, x: Float, y: Float) {
        // Digits and capitals have no descent, so center on cap height rather than the full line.
        canvas.drawText(s, x, y + text.textSize * 0.36f, text)
    }
}
