package io.github.djmcc34.rabbithole

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.shared.write

private const val MOST_PIXELS = 1_500_000 // 6 MB of memory

fun decodePicture(bytes: ByteArray): Bitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    if (size.outWidth <= 0) return null
    var less = 1
    while (size.outWidth.toLong() * size.outHeight / less / less > MOST_PIXELS) less *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = less })
}

/** A picture: whole, or closer with OK and the arrows. */
class PictureView(context: Context, private val again: () -> Unit, private val back: () -> Unit) : View(context) {
    var picture: Bitmap? = null
        set(value) { field = value; invalidate() }
    var message = context.getString(R.string.loading)
        set(value) { field = value; invalidate() }
    var failed = false
    private var zoom = false
    private var x = 0f
    private var y = 0f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0) back()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_5 -> if (event.repeatCount == 0) {
                if (failed) again() else zoom = !zoom
                x = 0f
                y = 0f
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> x += width / 5f
            KeyEvent.KEYCODE_DPAD_RIGHT -> x -= width / 5f
            KeyEvent.KEYCODE_DPAD_UP -> y += height / 5f
            KeyEvent.KEYCODE_DPAD_DOWN -> y -= height / 5f
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        paint.color = Color.WHITE
        val p = picture
        if (p == null) {
            paint.textSize = height / 19f
            message.split('\n').forEachIndexed { i, s -> paint.write(canvas, s, width / 2f, height / 2f + i * height / 14f, Paint.Align.CENTER) }
            return
        }
        val whole = minOf(width / p.width.toFloat(), height / p.height.toFloat())
        val scale = if (zoom) maxOf(whole * 2, 1f) else whole
        val w = p.width * scale
        val h = p.height * scale
        x = x.coerceIn(-maxOf(0f, (w - width) / 2), maxOf(0f, (w - width) / 2))
        y = y.coerceIn(-maxOf(0f, (h - height) / 2), maxOf(0f, (h - height) / 2))
        box.set((width - w) / 2 + x, (height - h) / 2 + y, (width + w) / 2 + x, (height + h) / 2 + y)
        paint.color = Color.WHITE // drawings are often black on nothing
        canvas.drawRect(box, paint)
        canvas.drawBitmap(p, null, box, paint)
    }
}
