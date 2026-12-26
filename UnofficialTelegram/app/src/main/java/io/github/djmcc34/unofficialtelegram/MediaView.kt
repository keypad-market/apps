package io.github.djmcc34.unofficialtelegram

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.KeyEvent
import java.io.IOException
import org.drinkless.tdlib.TdApi

private const val JUMP = 5000 // milliseconds

/** One photo or voice message, over the chat. Its file is downloaded now, not before. */
class MediaView(context: Context, private val closed: () -> Unit) : Screen(context) {
    var message: TdApi.Message? = null
        private set
    private var turn = 0 // answers for an earlier file are ignored
    private var loading: TdApi.File? = null
    private var trouble: String? = null

    private var picture: Bitmap? = null
    private var small: TdApi.PhotoSize? = null
    private var large: TdApi.PhotoSize? = null
    private var zoomed = false
    private var centerX = 0.5f // of the zoomed photo: which part is in the middle of the screen
    private var centerY = 0.5f
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val place = RectF()

    private var player: MediaPlayer? = null
    private val sound = context.getSystemService(AudioManager::class.java)
    private val speech = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(speech)
        .setOnAudioFocusChangeListener { if (it < 0) pause() }.build()

    // === SECTION: Opening and closing ===

    fun open(m: TdApi.Message) {
        message = m
        when (val c = m.content) {
            is TdApi.MessagePhoto -> {
                small = best(c.photo)
                large = largest(c.photo)
                small?.let { load(it.photo, ::showPicture) }
            }
            is TdApi.MessageVoiceNote -> load(c.voiceNote.voice, ::play)
        }
    }

    fun close() {
        if (message == null) return
        stopLoading()
        player?.release()
        player = null
        sound.abandonAudioFocusRequest(focus)
        message = null
        picture = null
        small = null
        large = null
        zoomed = false
        trouble = null
        keepScreenOn = false
        closed()
    }

    private fun stopLoading() {
        turn++
        loading?.let { Telegram.ask(TdApi.CancelDownloadFile(it.id, false)) }
        loading = null
    }

    private fun load(file: TdApi.File, then: (String) -> Unit) {
        stopLoading()
        val mine = turn
        val m = message ?: return
        loading = file
        trouble = null
        Telegram.download(file.id) { path, error ->
            if (turn != mine) return@download
            loading = null
            if (path == null) trouble = error else {
                Telegram.ask(TdApi.OpenMessageContent(m.chatId, m.id)) // the others may see that you listened, like in the official app
                then(path)
            }
            invalidate()
        }
        invalidate()
    }

    /** TDLib tells how far a download is. */
    fun progress(file: TdApi.File) {
        if (file.id != loading?.id) return
        loading = file
        invalidate()
    }

    private fun percent(): String {
        val file = loading ?: return ""
        val size = maxOf(file.size, file.expectedSize, 1)
        val problem = connectionText()
        return if (problem != 0) context.getString(problem) else context.getString(R.string.loading_percent, (file.local?.downloadedSize ?: 0) * 100 / size)
    }

    // === SECTION: Photo ===

    private fun showPicture(path: String) {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, size)
        var smaller = 1
        while (maxOf(size.outWidth, size.outHeight) / smaller > 2560) smaller *= 2
        val read = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = smaller })
        if (read != null) picture = read else trouble = context.getString(R.string.cannot_open)
    }

    private fun zoom() {
        zoomed = !zoomed
        centerX = 0.5f
        centerY = 0.5f
        val more = large ?: return
        if (zoomed && more !== small) load(more.photo) {
            small = more // from now on there is nothing larger to load
            showPicture(it)
        }
    }

    private fun drawPicture(canvas: Canvas, photo: Bitmap) {
        val high = (height - foot).toFloat()
        val fit = minOf(width.toFloat() / photo.width, high / photo.height)
        val full = maxOf(large?.width ?: 0, photo.width).toFloat()
        val wide = if (zoomed) maxOf(full, photo.width * fit * 2) else photo.width * fit
        val tall = wide * photo.height / photo.width
        // Not further than the photo's edges.
        fun center(at: Float, size: Float, room: Float) = if (size <= room) 0.5f else at.coerceIn(room / 2 / size, 1 - room / 2 / size)
        centerX = center(centerX, wide, width.toFloat())
        centerY = center(centerY, tall, high)
        val x = width / 2f - centerX * wide
        val y = high / 2f - centerY * tall
        place.set(x, y, x + wide, y + tall)
        canvas.drawBitmap(photo, null, place, smooth)
        if (zoomed) step = floatArrayOf(width / 2.5f / wide, high / 2.5f / tall)
    }

    private var step = floatArrayOf(0f, 0f)

    // === SECTION: Voice message ===

    private fun play(path: String) {
        val mine = MediaPlayer()
        try {
            mine.setAudioAttributes(speech)
            mine.setDataSource(path)
            mine.prepare()
        } catch (e: IOException) {
            mine.release()
            trouble = context.getString(R.string.cannot_open)
            return
        }
        mine.setOnCompletionListener {
            it.seekTo(0)
            pause()
        }
        player = mine
        resume()
    }

    private fun resume() {
        val p = player ?: return
        if (sound.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        p.start()
        keepScreenOn = true
        invalidate()
    }

    /** Also called when the app leaves the screen, or something else wants to be heard. */
    fun pause() {
        val p = player ?: return
        if (p.isPlaying) p.pause()
        sound.abandonAudioFocusRequest(focus)
        keepScreenOn = false
        invalidate()
    }

    private fun drawVoice(canvas: Canvas, p: MediaPlayer) {
        val all = p.duration.coerceAtLeast(1)
        val at = p.currentPosition.coerceIn(0, all)
        val times = "${clock(at / 1000)} / ${clock((all + 500) / 1000)}"
        drawText(canvas, times, 120 - textWidth(times, 24f, bold = true) / 2, 130f, 24f, Color.WHITE, bold = true)
        fill.color = HEADER
        canvas.drawRect(12 * unit, 160 * unit, 228 * unit, 168 * unit, fill)
        fill.color = SELECTED
        canvas.drawRect(12 * unit, 160 * unit, (12 + 216f * at / all) * unit, 168 * unit, fill)
        val hint = context.getString(R.string.voice_keys)
        drawText(canvas, hint, 120 - textWidth(hint, 13f) / 2, 190f, 13f, DIM)
        if (p.isPlaying) postInvalidateDelayed(200)
    }

    // === SECTION: Keys and drawing ===

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        val p = player
        when (keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) close()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) when {
                p != null -> if (p.isPlaying) pause() else resume()
                picture != null -> zoom()
                trouble != null -> message?.let(::open)
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (p != null) p.seekTo((p.currentPosition - JUMP).coerceAtLeast(0)) else centerX -= step[0]
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (p != null) p.seekTo((p.currentPosition + JUMP).coerceAtMost(p.duration)) else centerX += step[0]
            KeyEvent.KEYCODE_DPAD_UP -> centerY -= step[1]
            KeyEvent.KEYCODE_DPAD_DOWN -> centerY += step[1]
            else -> return super.onKeyDown(keyCode, event)
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val m = message ?: return
        canvas.drawColor(BACKGROUND)
        fill.style = Paint.Style.FILL
        val photo = picture
        val p = player
        val hint = when {
            p != null -> if (p.isPlaying) R.string.ok_pause else R.string.ok_play
            photo != null -> if (zoomed) R.string.ok_whole else R.string.ok_larger
            trouble != null -> R.string.ok_retry
            else -> 0
        }
        if (photo != null) drawPicture(canvas, photo) else if (p != null) drawVoice(canvas, p)
        val words = trouble ?: percent()
        if (words.isNotEmpty()) {
            val text = lines(words, 15f, Color.WHITE)
            val y = if (photo == null) bar + 16 * unit else height - foot - text.height - 6 * unit
            if (photo != null) {
                fill.color = BACKGROUND
                canvas.drawRect(0f, y - 4 * unit, width.toFloat(), (height - foot).toFloat(), fill)
            }
            draw(canvas, text, 6 * unit, y)
        }
        // A photo gets the whole screen, but for the line with the keys.
        val title = if (photo != null) null else context.getString(if (m.content is TdApi.MessagePhoto) R.string.photo else R.string.voice)
        drawBars(canvas, title, Telegram.chats.name(m.senderId), hint, R.string.back)
    }
}
