package io.github.djmcc34.dogear

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import android.view.View
import io.github.djmcc34.shared.BACKGROUND
import io.github.djmcc34.shared.DIM
import io.github.djmcc34.shared.HEADER
import io.github.djmcc34.shared.SELECTED
import io.github.djmcc34.shared.ask
import io.github.djmcc34.shared.choose
import io.github.djmcc34.shared.tell
import io.github.djmcc34.shared.turned
import io.github.djmcc34.shared.write
import java.io.File
import kotlin.math.roundToInt

/** Shows a PDF or a picture. The place is kept in the [Book] itself; what is seen comes from [FileService]. */
class ReaderView(
    context: Context, private val settings: SharedPreferences,
    private val save: () -> Unit, private val turn: () -> Unit, private val close: (error: Int?) -> Unit,
) : View(context) {
    /** A drawn part of a page, and how it was last on the screen, for while the next page is on its way. */
    private class Tile(val page: Int, val sheet: Sheet, val box: Box, val scale: Float, val image: Bitmap) {
        var shownScale = scale
        var shownLeft = box.left
        var shownTop = box.top
    }

    private var book: Book? = null
    private var link: Link? = null
    private var service: IBinder? = null
    private val sheets = HashMap<Int, Sheet>()
    private var tile: Tile? = null
    private var badPage = -1
    @Volatile private var wanted = 0
    private var done = 0
    private var moved = false

    private val isPicture get() = book?.kind == Kind.PICTURE
    private val crop get() = !isPicture && settings.getBoolean("crop", true)
    /** Pictures have their own switch: a photo looks like a negative. */
    private val nightKey get() = if (isPicture) "nightPictures" else "night"
    private val night get() = settings.getBoolean(nightKey, false)
    private val sideways get() = settings.getBoolean("sideways", false)

    /** Only once the file is open: a message about a bad file would be cut off by the turning screen. */
    val wantsSideways get() = opened && sideways
    private var opened = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paper = Paint(Paint.FILTER_BITMAP_FLAG)
    private val inverted = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
        -1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f,
    )))
    private val place = RectF()
    private val mark = Path()

    private val bar get() = maxOf(width, height) * 0.075f
    private val paperHeight get() = height - bar.toInt()

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    // === Opening and drawing in the background ===

    fun open(book: Book, file: File) {
        stop()
        this.book = book
        val isPicture = isPicture
        link = Link(context, { binder ->
            background({
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    binder.call(OPEN, {
                        it.writeInt(if (isPicture) 1 else 0)
                        it.writeFileDescriptor(fd.fileDescriptor)
                    }, Parcel::readInt)
                }
            }, { fail(it) }) {
                if (it == 0) return@background fail(null)
                service = binder
                book.pages = it
                book.page = book.page.coerceIn(0, it - 1)
                save()
                opened = true
                turn()
                if (sideways == width > height) draw() // or else after the turn, in onSizeChanged
            }
        }, {
            // If it ended while drawing, this page was too much for it, and the others can still be read.
            if (service == null) fail(null) else {
                service = null
                if (wanted != done) pageFailed(book.page)
            }
        })
        invalidate()
    }

    fun stop() {
        link?.close()
        link = null
        service = null
        tile?.image?.recycle()
        tile = null
        sheets.clear()
        badPage = -1
        done = wanted
        opened = false
        book = null
    }

    private fun fail(e: Exception?) = close(if (e is SecurityException) R.string.password else R.string.broken)

    private fun pageFailed(page: Int) {
        badPage = page
        done = wanted
        invalidate()
    }

    private fun frame(): Frame? {
        val book = book ?: return null
        return sheets[book.page]?.let { Frame(it, crop, width, paperHeight, book.zoom) }
    }

    /** Shows the place in the book: at once if that part is drawn already, or as soon as it is. */
    private fun draw() {
        invalidate()
        val book = book ?: return
        val binder = service ?: return
        if (width == 0 || paperHeight <= 0 || book.page == badPage) return
        badPage = -1
        val frame = frame()
        if (frame != null) {
            book.left = frame.left(book.left)
            book.top = frame.top(book.top)
            tile?.let { if (it.page == book.page && it.scale == frame.scale && frame.enough(it.box, book.left, book.top)) return }
        }
        val mine = ++wanted
        val (page, zoom) = book.page to book.zoom
        val (left, top) = book.left to book.top
        val known = sheets[page]
        val (w, h, crop) = Triple(width, paperHeight, crop)
        link?.background({
            // While a key is held, only the newest wish counts.
            if (mine != wanted) null else {
                val sheet = known ?: binder.call(SHEET, { it.writeInt(page) }) {
                    Sheet(it.readFloat(), it.readFloat(), Box(it.readFloat(), it.readFloat(), it.readFloat(), it.readFloat()))
                }
                val f = Frame(sheet, crop, w, h, zoom)
                val box = f.tile(f.left(left), f.top(top))
                binder.call(DRAW, {
                    it.writeInt(page)
                    floatArrayOf(f.scale, box.left, box.top).forEach(it::writeFloat)
                    it.writeInt(pixels(box.right - box.left, f.scale))
                    it.writeInt(pixels(box.bottom - box.top, f.scale))
                }) { Tile(page, sheet, box, f.scale, Bitmap.CREATOR.createFromParcel(it)) }
            }
        }, { if (page == book.page) pageFailed(page) }) { new ->
            sheets[new.page] = new.sheet
            if (mine == wanted) done = mine
            if (new.page != book.page) return@background new.image.recycle()
            tile?.image?.recycle()
            tile = new
            draw() // the place may have changed meanwhile
        }
    }

    // === Moving ===

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = draw()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val first = event.repeatCount == 0
        val book = book ?: return super.onKeyDown(keyCode, event)
        when (turned(keyCode, context)) {
            KeyEvent.KEYCODE_DPAD_UP -> move(-0.2f, first)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(0.2f, first)
            KeyEvent.KEYCODE_DPAD_LEFT -> aside(-0.2f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> aside(0.2f)
            KeyEvent.KEYCODE_2 -> if (first) move(-0.9f, true)
            KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (first) move(0.9f, true)
            KeyEvent.KEYCODE_4 -> go(book.page - 1)
            KeyEvent.KEYCODE_6 -> go(book.page + 1)
            KeyEvent.KEYCODE_STAR -> if (first) zoom(ZOOMS.lastOrNull { it < book.zoom })
            KeyEvent.KEYCODE_POUND -> if (first) zoom(ZOOMS.firstOrNull { it > book.zoom })
            KeyEvent.KEYCODE_0 -> if (first && !isPicture) toggleBookmark()
            KeyEvent.KEYCODE_SOFT_LEFT, KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_MENU -> if (first) showMenu()
            KeyEvent.KEYCODE_BACK -> if (first) close(null)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** Not on every repeat of a held key. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (moved) save()
        moved = false
        return super.onKeyUp(keyCode, event)
    }

    /** Up or down by a part of the screen. At the end of the page a new press, not a held key, goes to the next one. */
    private fun move(screens: Float, first: Boolean) {
        val (book, frame) = (book ?: return) to (frame() ?: return)
        val to = frame.top(book.top + screens * frame.tall)
        when {
            (to - book.top) * frame.scale !in -1f..1f -> {
                book.top = to
                moved = true
            }
            !first -> return
            screens > 0 -> return go(book.page + 1)
            else -> return go(book.page - 1, Float.POSITIVE_INFINITY)
        }
        draw()
    }

    private fun aside(screens: Float) {
        val (book, frame) = (book ?: return) to (frame() ?: return)
        book.left = frame.left(book.left + screens * frame.wide)
        moved = true
        draw()
    }

    private fun go(page: Int, top: Float = Float.NEGATIVE_INFINITY) {
        val book = book ?: return
        if (page !in 0 until book.pages) return
        book.page = page
        book.left = Float.NEGATIVE_INFINITY
        book.top = top
        save()
        draw()
    }

    /** What is at the top left stays there. */
    private fun zoom(to: Float?) {
        book?.zoom = to ?: return
        save()
        draw()
    }

    private fun toggleBookmark() {
        val book = book ?: return
        if (book.pages == 0) return
        if (!book.bookmarks.remove(book.page)) book.bookmarks += book.page
        save()
        invalidate()
    }

    // === Menu ===

    private fun showMenu() {
        val book = book ?: return
        fun switch(key: String, now: Boolean, on: Int, off: Int, then: () -> Unit) = context.getString(if (now) on else off) to {
            settings.edit().putBoolean(key, !now).apply()
            then()
        }
        choose(context, null, buildList {
            add(context.getString(R.string.files_menu) to { close(null) })
            if (book.pages > 0 && !isPicture) {
                add(context.getString(R.string.go_to_page) to {
                    ask(context, context.getString(R.string.go_to_page_title, book.pages), "", true) {
                        go((it.toIntOrNull() ?: return@ask).coerceIn(1, book.pages) - 1)
                    }
                })
                val marked = book.page in book.bookmarks
                add(context.getString(if (marked) R.string.bookmark_remove else R.string.bookmark_add) to ::toggleBookmark)
                if (book.bookmarks.isNotEmpty()) add(context.getString(R.string.bookmarks, book.bookmarks.size) to {
                    choose(context, context.getString(R.string.bookmarks_title), book.bookmarks.map {
                        context.getString(R.string.page, it + 1) to { go(it) }
                    })
                })
            }
            add(switch(nightKey, night, R.string.night_on, R.string.night_off, ::invalidate))
            if (!isPicture) add(switch("crop", crop, R.string.crop_on, R.string.crop_off, ::draw))
            add(switch("sideways", sideways, R.string.sideways_on, R.string.sideways_off, turn))
            if (book.zoom != 1f) add(context.getString(R.string.fit_width) to { zoom(1f) })
            add(context.getString(R.string.help) to { tell(context, context.getString(if (isPicture) R.string.picture_help else R.string.reader_help)) })
        })
    }

    // === Drawing on the screen ===

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val book = book ?: return
        val bottom = paperHeight.toFloat()
        val middle = width / 2f
        text.color = Color.WHITE
        text.textSize = bar * 0.68f
        if (book.page == badPage) {
            text.write(canvas, context.getString(R.string.bad_page), middle, bottom * 0.45f, Paint.Align.CENTER)
            text.write(canvas, context.getString(R.string.bad_page_hint), middle, bottom * 0.55f, Paint.Align.CENTER)
        } else tile?.let { drawTile(canvas, book, it) }
            ?: text.write(canvas, context.getString(R.string.opening), middle, bottom / 2, Paint.Align.CENTER)

        fill.color = HEADER
        canvas.drawRect(0f, bottom, width.toFloat(), height.toFloat(), fill)
        val pad = bar * 0.3f
        val y = (bottom + height) / 2
        text.textSize = bar * 0.62f
        text.write(canvas, context.getString(R.string.menu), pad, y, Paint.Align.LEFT)
        if (book.pages == 0) return
        val atEnd = frame()?.let { (it.lastTop - book.top) * it.scale <= 1f } ?: false
        val ok = if (atEnd && book.page < book.pages - 1) R.string.ok_next else R.string.ok_down
        text.write(canvas, context.getString(ok), width - pad, y, Paint.Align.RIGHT)
        text.color = DIM
        val numbers = if (isPicture) context.getString(R.string.zoom, book.zoom.toString().removeSuffix(".0"))
        else context.getString(R.string.position, book.page + 1, book.pages)
        text.write(canvas, if (wanted == done) numbers else "$numbers …", middle, y, Paint.Align.CENTER)
        if (book.page in book.bookmarks) drawMark(canvas, middle - text.measureText(numbers) / 2 - bar * 0.65f, bottom + bar * 0.25f, bar * 0.5f)
    }

    /** A bookmarked page: a small page with a folded corner. On the page itself it would cover words. */
    private fun drawMark(canvas: Canvas, x: Float, y: Float, size: Float) {
        mark.rewind()
        mark.moveTo(x, y)
        mark.lineTo(x + size * 0.45f, y)
        mark.lineTo(x + size * 0.8f, y + size * 0.35f)
        mark.lineTo(x + size * 0.8f, y + size)
        mark.lineTo(x, y + size)
        mark.close()
        fill.color = SELECTED
        canvas.drawPath(mark, fill)
    }

    private fun drawTile(canvas: Canvas, book: Book, tile: Tile) {
        val frame = frame()
        if (tile.page == book.page && frame != null) {
            tile.shownScale = frame.scale
            tile.shownLeft = book.left
            tile.shownTop = book.top
        }
        paper.colorFilter = if (night) inverted else null
        // Whole pixels, or the letters would get blurred.
        val x = ((tile.box.left - tile.shownLeft) * tile.shownScale).roundToInt().toFloat()
        val y = ((tile.box.top - tile.shownTop) * tile.shownScale).roundToInt().toFloat()
        val grow = tile.shownScale / tile.scale
        place.set(x, y, x + tile.image.width * grow, y + tile.image.height * grow)
        canvas.drawBitmap(tile.image, null, place, paper)
    }
}
