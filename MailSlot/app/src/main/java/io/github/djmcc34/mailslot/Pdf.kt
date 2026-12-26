package io.github.djmcc34.mailslot

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.view.KeyEvent
import android.view.View
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val OPEN = IBinder.FIRST_CALL_TRANSACTION
private const val DRAW = OPEN + 1

/**
 * Draws PDF files in a process of its own that can't reach the mail, the passwords or the internet (isolatedProcess in the manifest).
 * PDFs come from strangers, and Android's code for them has had holes.
 */
class PdfService : Service() {
    private var pdf: PdfRenderer? = null

    override fun onBind(intent: Intent) = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (reply == null || code != OPEN && code != DRAW) return super.onTransact(code, data, reply, flags)
            // What goes wrong travels back to the app: a SecurityException means that the file has a password.
            try {
                if (code == OPEN) {
                    val opened = PdfRenderer(data.readFileDescriptor())
                    pdf = opened
                    reply.writeNoException()
                    reply.writeInt(opened.pageCount)
                } else draw(data, reply)
            } catch (e: IOException) {
                throw IllegalStateException(e)
            }
            return true
        }
    }

    /** One screenful of a page: [zoom] times as wide as the screen, seen from x and y on. */
    private fun draw(data: Parcel, reply: Parcel) = (pdf ?: throw IllegalStateException()).openPage(data.readInt()).use { page ->
        val zoom = data.readInt()
        val (x, y) = data.readInt() to data.readInt()
        val (w, h) = data.readInt() to data.readInt()
        val scale = w * zoom / page.width.coerceAtLeast(1).toFloat()
        val tall = (page.height * scale).toInt()
        val top = y.coerceIn(0, maxOf(0, tall - h))
        val screen = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(screen).drawRect(0f, 0f, w.toFloat(), (tall - top).toFloat(), Paint().apply { color = Color.WHITE })
        page.render(screen, null, Matrix().apply {
            setScale(scale, scale)
            postTranslate(-x.toFloat(), -top.toFloat())
        }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        reply.writeNoException()
        reply.writeInt(top)
        reply.writeInt(tall)
        screen.writeToParcel(reply, 0)
    }
}

/** Shows a PDF file. */
class PdfForm(context: Context, private val close: () -> Unit) : Form(context) {
    private class Shown(val page: Int, val top: Int, val tall: Int, val image: Bitmap)

    private var link: ServiceConnection? = null
    private var service: IBinder? = null
    private var thread: ExecutorService? = null
    private var pages = 0
    private var page = 0
    private var zoom = 1
    private var x = 0
    private var y = 0
    @Volatile private var wanted = 0
    private var shown: Shown? = null

    private val paper = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            shown?.let { canvas.drawBitmap(it.image, 0f, 0f, null) }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = draw()

        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            val first = event.repeatCount == 0
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_2 -> if (y > 0) move(0, -1) else if (first && page > 0) go(page - 1, Int.MAX_VALUE)
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_8 -> shown?.let { if (y < it.tall - height) move(0, 1) else if (first) go(page + 1) }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_4 -> move(-1, 0)
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_6 -> move(1, 0)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_5 -> if (first) zoomTo(zoom % 3 + 1)
                KeyEvent.KEYCODE_POUND -> if (first) go(page + 1)
                KeyEvent.KEYCODE_STAR -> if (first) go(page - 1)
                else -> return super.onKeyDown(keyCode, event)
            }
            return true
        }
    }

    init {
        content.setPadding(0, 0, 0, 0)
        status.setPadding(px(6f), px(6f), px(6f), px(6f))
        content.addView(status)
        paper.isFocusable = true
        content.addView(paper, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun open(uri: Uri, name: String) {
        stop()
        title.text = name
        corner.text = ""
        okHint.text = ""
        page = 0
        zoom = 1
        x = 0
        y = 0
        say(R.string.opening)
        paper.requestFocus()
        thread = Executors.newSingleThreadExecutor()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(at: ComponentName, binder: IBinder) = background({
                val file = context.contentResolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException()
                file.use { call(binder, OPEN, { it.writeFileDescriptor(file.fileDescriptor) }, Parcel::readInt) }
            }) {
                service = binder
                pages = it
                okHint.setText(R.string.ok_zoom)
                status.visibility = View.GONE
                draw()
            }

            // The file made the other process crash. Android would start it again, and so on.
            override fun onServiceDisconnected(at: ComponentName) = fail(null)
        }
        link = connection
        context.bindService(Intent(context, PdfService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    fun stop() {
        link?.let { context.unbindService(it) }
        link = null
        service = null
        thread?.shutdown()
        thread = null
        shown = null
        pages = 0
    }

    private fun fail(e: Throwable?) {
        stop()
        okHint.text = ""
        paper.invalidate()
        say(if (e is SecurityException) R.string.pdf_password else R.string.pdf_broken)
    }

    private fun <T> background(job: () -> T?, done: (T) -> Unit) {
        val mine = thread ?: return
        mine.execute {
            val (result, error) = try {
                job() to null
            } catch (e: Exception) { // it comes from the other process
                null to e
            }
            post {
                if (thread != mine) return@post
                if (error != null) fail(error) else if (result != null) done(result)
            }
        }
    }

    private fun <T> call(binder: IBinder, code: Int, write: (Parcel) -> Unit, read: (Parcel) -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            write(data)
            binder.transact(code, data, reply, 0)
            reply.readException()
            return read(reply)
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun draw() {
        val (w, h) = paper.width to paper.height
        val binder = service ?: return
        if (w == 0 || h == 0) return
        val ask = intArrayOf(page, zoom, x, y, w, h)
        val mine = ++wanted
        background({
            // While a key is held, only the newest wish counts.
            if (mine != wanted) null else call(binder, DRAW, { p -> ask.forEach(p::writeInt) }) {
                Shown(ask[0], it.readInt(), it.readInt(), Bitmap.CREATOR.createFromParcel(it))
            }
        }) {
            shown = it
            if (mine == wanted) y = it.top
            corner.text = context.getString(R.string.position, it.page + 1, pages)
            paper.invalidate()
        }
    }

    private fun move(right: Int, down: Int) {
        val tall = shown?.tall ?: return
        x = (x + right * paper.width / 3).coerceIn(0, paper.width * (zoom - 1))
        y = (y + down * paper.height / 3).coerceIn(0, maxOf(0, tall - paper.height))
        draw()
    }

    private fun go(to: Int, from: Int = 0) {
        if (to !in 0 until pages) return
        page = to
        x = 0
        y = from
        draw()
    }

    /** The top line stays at the top, seen from where lines begin. */
    private fun zoomTo(new: Int) {
        x = 0
        y = y * new / zoom
        zoom = new
        draw()
    }

    override fun showMenu() = choose(buildList {
        if (page < pages - 1) add(R.string.next_page to { go(page + 1) })
        if (page > 0) add(R.string.page_before to { go(page - 1) })
        add(R.string.close to ::leave)
        add(R.string.help to { showText(context, context.getString(R.string.pdf_help)) })
    })

    override fun leave() {
        stop()
        close()
    }
}
