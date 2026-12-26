package io.github.djmcc34.unofficialtelegram

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.view.KeyEvent
import org.drinkless.tdlib.TdApi

/** The first screen, and the QR code to scan with another phone. */
class LoginView(context: Context, private val useQr: () -> Unit, private val useNumber: () -> Unit) : Screen(context) {
    /** Shows the QR code instead of the first screen. */
    var scanning = false
        set(value) {
            field = value
            invalidate()
        }
    /** What went wrong, or null. */
    var status: String? = null
        set(value) {
            field = value
            invalidate()
        }
    private var selected = 0
    private var link = ""
    private var code: Array<BooleanArray>? = null

    private val choices = listOf(R.string.use_qr to useQr, R.string.use_number to useNumber, R.string.help to ::help)
    private fun help() = showText(context, context.getString(R.string.login_help))

    /** Until TDLib is ready there is nothing to choose. */
    private val waiting get() = Telegram.login.let { it == null || it is TdApi.AuthorizationStateWaitTdlibParameters || it is TdApi.AuthorizationStateLoggingOut || it is TdApi.AuthorizationStateClosing }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> if (first) selected = Math.floorMod(selected - 1, choices.size)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> if (first) selected = Math.floorMod(selected + 1, choices.size)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> event.startTracking()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu(context, choices)
            KeyEvent.KEYCODE_BACK -> if (first) if (scanning) scanning = false else (context as Activity).finish()
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    /** OK works when it is let go. Else the keyboard of the next screen would take that for its own OK, and send. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_5) return super.onKeyUp(keyCode, event)
        if (event.isTracking && !event.isCanceled) if (scanning) useNumber() else if (!waiting) choices[selected].second()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val trouble = connectionText()
        if (scanning) return drawQr(canvas, trouble)
        canvas.drawColor(BACKGROUND)
        val left = 6 * unit
        var y = bar + 6 * unit
        for ((words, color) in listOf(context.getString(R.string.full_name) to Color.WHITE, context.getString(R.string.about) to Color.WHITE,
            (status ?: context.getString(if (Telegram.loggedOut) R.string.logged_out else R.string.needs_other)) to if (status == null) DIM else SELECTED)) {
            val layout = lines(words, if (y < bar + 10 * unit) 15f else 14f, color, bold = y < bar + 10 * unit)
            draw(canvas, layout, left, y)
            y += layout.height + 6 * unit
        }
        val state = Telegram.failure ?: if (waiting) context.getString(R.string.starting) else null
        if (state != null) draw(canvas, lines(state, 15f, SELECTED), left, 200 * unit) else choices.forEachIndexed { i, (name, _) ->
            val on = i == selected
            val top = 200f + i * 32
            fill.color = if (on) SELECTED else FIELD
            canvas.drawRect(left, top * unit, 234 * unit, (top + 27) * unit, fill)
            drawText(canvas, context.getString(name), 13f, top + 13.5f, 15f, if (on) Color.BLACK else Color.WHITE, bold = on)
        }
        drawBars(canvas, context.getString(R.string.welcome), if (trouble == 0 || waiting) "" else context.getString(trouble), if (state == null) R.string.ok_choose else 0)
    }

    private fun drawQr(canvas: Canvas, trouble: Int) {
        canvas.drawColor(Color.WHITE)
        val now = (Telegram.login as? TdApi.AuthorizationStateWaitOtherDeviceConfirmation)?.link
        if (now != null && now != link) {
            link = now
            code = qr(now)
        }
        val shown = code.takeIf { now != null }
        if (shown == null) draw(canvas, lines(status ?: context.getString(R.string.getting_code), 15f, Color.BLACK), 6 * unit, 60 * unit) else {
            val square = (216 * unit / shown.size).toInt()
            val left = (width - shown.size * square) / 2
            val top = (42 * unit).toInt()
            fill.color = Color.BLACK
            for (y in shown.indices) for (x in shown.indices) if (shown[y][x]) {
                val at = left + x * square
                val down = top + y * square
                canvas.drawRect(at.toFloat(), down.toFloat(), (at + square).toFloat(), (down + square).toFloat(), fill)
            }
            drawText(canvas, context.getString(R.string.scan_where), 6f, 265f, 13f, Color.BLACK)
            drawText(canvas, context.getString(R.string.scan_path), 6f, 283f, 13f, Color.BLACK, bold = true)
        }
        drawBars(canvas, context.getString(R.string.log_in), context.getString(if (trouble == 0) R.string.renews else trouble), R.string.ok_number)
    }
}
