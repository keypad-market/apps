package io.github.djmcc34.unofficialtelegram

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup

const val EMOJIS_IN_ROW = 6
private const val CELL = 38f
private const val LINE = 40f

/**
 * What to do with a message: a row of [emojis] to react with, and [actions] below it. The first action is chosen beforehand:
 * that way pressing OK twice by accident sends nothing. [mine] are your reactions so far; choosing one takes it back.
 */
class Sheet(
    context: Context, private val emojis: List<String>, private val mine: Set<String>, private val actions: List<Pair<Int, () -> Unit>>,
    private val react: (String) -> Unit,
) : Dialog(context) {

    private inner class Rows(context: Context) : View(context) {
        private val unit = resources.displayMetrics.heightPixels / 320f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var action = if (actions.isEmpty()) -1 else 0 // -1 is the row of emojis
        private var at = 0
        private var left = 0

        init {
            isFocusable = true
            isFocusableInTouchMode = true
            defaultFocusHighlightEnabled = false
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val rows = (if (emojis.isEmpty()) 0f else LINE + 8) + actions.size * LINE
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), ((rows + 8) * unit).toInt())
        }

        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (action < 0) at = (at - 1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (action < 0) at = (at + 1).coerceAtMost(emojis.lastIndex)
                KeyEvent.KEYCODE_DPAD_UP -> action = (action - 1).coerceAtLeast(if (emojis.isEmpty()) 0 else -1)
                KeyEvent.KEYCODE_DPAD_DOWN -> action = (action + 1).coerceAtMost(actions.lastIndex)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (event.repeatCount == 0) {
                    dismiss()
                    if (action >= 0) actions[action].second() else react(emojis[at])
                }
                KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0) dismiss()
                else -> return super.onKeyDown(keyCode, event)
            }
            left = left.coerceIn(maxOf(0, at - EMOJIS_IN_ROW + 1), at)
            invalidate()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            canvas.scale(unit, unit)
            paint.style = Paint.Style.FILL
            if (emojis.isNotEmpty()) {
                paint.textAlign = Paint.Align.CENTER
                for (i in left until minOf(emojis.size, left + EMOJIS_IN_ROW)) {
                    val x = 6 + (i - left + 0.5f) * CELL
                    val y = 4 + LINE / 2
                    if (action < 0 && i == at) {
                        paint.color = SELECTED
                        paint.style = Paint.Style.STROKE // most emojis are yellow themselves
                        paint.strokeWidth = 3f
                        canvas.drawCircle(x, y, 17.5f, paint)
                        paint.style = Paint.Style.FILL
                    }
                    paint.color = Color.WHITE
                    paint.textSize = 22f
                    canvas.drawText(coloured(emojis[i]), x, y + 8, paint)
                    if (emojis[i] in mine) {
                        paint.color = SELECTED
                        canvas.drawRect(x - 8, y + 11.5f, x + 8, y + 13.5f, paint)
                    }
                }
                // Where there is more to the left or right.
                paint.color = DIM
                paint.textSize = 16f
                if (left > 0) canvas.drawText("‹", 4f, 29f, paint)
                if (left + EMOJIS_IN_ROW < emojis.size) canvas.drawText("›", 236f, 29f, paint)
            }
            for ((i, one) in actions.withIndex()) {
                val top = height / unit - (actions.size - i) * LINE - 4
                if (action == i) {
                    paint.color = SELECTED
                    canvas.drawRect(0f, top, width / unit, top + LINE, paint)
                }
                paint.color = if (action == i) Color.BLACK else Color.WHITE
                paint.textSize = 17f
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText(context.getString(one.first), 14f, top + 26, paint)
            }
        }
    }

    init {
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val rows = Rows(context)
        setContentView(rows)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(HEADER))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        rows.requestFocus()
    }
}
