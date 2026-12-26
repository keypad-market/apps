package io.github.djmcc34.dogear

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.text.DateFormat
import java.text.SimpleDateFormat
import kotlin.math.min

const val OPEN = IBinder.FIRST_CALL_TRANSACTION
const val SHEET = OPEN + 1
const val DRAW = OPEN + 2
const val CONVERT = OPEN + 3
const val EXTRACT = OPEN + 4
const val TABLE = OPEN + 5

/**
 * Reads files in a process of its own without any rights (isolatedProcess in the manifest). Files come from strangers, and
 * Android's code for them has had holes. A page that needs too much memory also ends this process and not the app.
 */
class FileService : Service() {
    /** Something to look at in parts: a page of a PDF or a picture. */
    private interface Sight {
        val width: Int
        val height: Int
        fun render(into: Bitmap, scale: Float, left: Float, top: Float)
    }

    private class PdfPage(val page: PdfRenderer.Page) : Sight {
        override val width = page.width.coerceAtLeast(1)
        override val height = page.height.coerceAtLeast(1)
        override fun render(into: Bitmap, scale: Float, left: Float, top: Float) = page.render(into, null, Matrix().apply {
            setTranslate(-left, -top)
            postScale(scale, scale)
        }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    }

    private class Picture(private val file: ParcelFileDescriptor) : Sight {
        // Cameras store the picture lying down and say how to turn it.
        private val turned = when (ExifInterface(file.fileDescriptor).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
            else -> 0
        }
        // Reading a part of a JPG crashes in a process without rights on this phone (docs/notes.md), so those are read whole.
        private val decoder = if (file.rewound { FileInputStream(it).read() } == 0xFF) null
        else file.rewound { BitmapRegionDecoder.newInstance(it, false) } ?: throw IOException()
        private val stored = if (decoder != null) Rect(0, 0, decoder.width, decoder.height) else {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            file.rewound { BitmapFactory.decodeFileDescriptor(it, null, size) }
            if (size.outWidth <= 0 || size.outHeight <= 0) throw IOException()
            Rect(0, 0, size.outWidth, size.outHeight)
        }
        private var whole: Bitmap? = null
        private var wholeSample = 0
        override val width = if (turned % 180 == 0) stored.width() else stored.height()
        override val height = if (turned % 180 == 0) stored.height() else stored.width()

        /** From the stored picture to the one that is seen. */
        private val turn = Matrix().apply {
            setRotate(turned.toFloat())
            val all = RectF(stored).also(::mapRect)
            postTranslate(-all.left, -all.top)
        }

        override fun render(into: Bitmap, scale: Float, left: Float, top: Float) {
            val seen = RectF(left, top, left + into.width / scale, top + into.height / scale)
            Matrix().also(turn::invert).mapRect(seen)
            val part = Rect()
            seen.roundOut(part)
            if (!part.intersect(stored)) return
            // Large pictures are read at a half, a quarter and so on.
            val options = BitmapFactory.Options().apply { inSampleSize = Integer.highestOneBit((1 / scale).toInt().coerceIn(1, 1 shl 10)) }
            val piece = decoder?.run { decodeRegion(part, options) ?: throw IOException() } ?: whole(options).also { part.set(stored) }
            Canvas(into).run {
                scale(scale, scale)
                translate(-left, -top)
                concat(turn)
                drawBitmap(piece, null, part, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            if (piece !== whole) piece.recycle()
        }

        /** Kept for moving around. At most 32 MB: photos of over 16 megapixels are a little less sharp at the largest zoom. */
        private fun whole(options: BitmapFactory.Options): Bitmap {
            fun pixels() = stored.width().toLong() * stored.height() / options.inSampleSize / options.inSampleSize
            while (pixels() > 16_000_000) options.inSampleSize *= 2
            whole?.let { if (wholeSample == options.inSampleSize) return it }
            whole?.recycle()
            whole = null
            if (pixels() > 4_000_000) options.inPreferredConfig = Bitmap.Config.RGB_565
            return (file.rewound { BitmapFactory.decodeFileDescriptor(it, null, options) } ?: throw IOException()).also {
                whole = it
                wholeSample = options.inSampleSize
            }
        }

        fun close() {
            decoder?.recycle()
            whole?.recycle()
            file.close()
        }
    }

    private var pdf: PdfRenderer? = null
    private var page: PdfPage? = null
    private var picture: Picture? = null
    private var tile: Bitmap? = null
    @Volatile private var stopped = false

    override fun onBind(intent: Intent) = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (reply == null || code !in OPEN..TABLE) return super.onTransact(code, data, reply, flags)
            // What goes wrong travels back to the app, but Android only sends some kinds of exceptions.
            try {
                when (code) {
                    OPEN -> open(data, reply)
                    SHEET -> measure(sight(data.readInt()), reply)
                    DRAW -> draw(sight(data.readInt()), data, reply)
                    CONVERT -> data.files { parts, to -> Word(parts).convert(to) }
                    TABLE -> table(data)
                    EXTRACT -> data.files { parts, to -> extract(parts, data.readString().orEmpty(), to) }
                }
                if (code >= CONVERT) reply.writeNoException()
            } catch (e: TooLarge) {
                throw UnsupportedOperationException(e)
            } catch (e: IOException) {
                throw IllegalStateException(e)
            } catch (e: SecurityException) { // a PDF with a password
                throw e
            } catch (e: RuntimeException) {
                throw IllegalStateException(e)
            }
            return true
        }
    }

    /** A sheet by its number, or a CSV file when that is -1. */
    private fun table(data: Parcel) = data.files { parts, to ->
        val (sheet, encoding) = data.readInt() to data.readString().orEmpty()
        if (sheet < 0) convertCsv(parts.open(), encoding, to) { stopped } else Excel(parts, shortDate()).convert(sheet, to)
    }

    /** The short date of the phone's country, the way Excel writes formats: "M/d/yy" becomes "m/d/yyyy". */
    private fun shortDate() = (DateFormat.getDateInstance(DateFormat.SHORT) as? SimpleDateFormat)?.toPattern()?.lowercase()?.replace(Regex("y+"), "yyyy") ?: "m/d/yyyy"

    private fun Parcel.files(use: (Parts, FileOutputStream) -> Unit) {
        readFileDescriptor().use { from ->
            readFileDescriptor().use { to ->
                use(Parts({ from.rewound { FileInputStream(it) } }, stopped = { stopped }), FileOutputStream(to.fileDescriptor))
            }
        }
    }

    private fun open(data: Parcel, reply: Parcel) {
        val isPicture = data.readInt() == 1
        val file = data.readFileDescriptor()
        val pages = if (isPicture) {
            picture = Picture(file)
            1
        } else PdfRenderer(file).also { pdf = it }.pageCount
        reply.writeNoException()
        reply.writeInt(pages)
    }

    /** A PDF page stays open, as moving around on it is much faster that way. Android allows one at a time. */
    private fun sight(index: Int): Sight {
        picture?.let { return it }
        page?.let { if (it.page.index == index) return it }
        page?.page?.close()
        page = null
        return PdfPage((pdf ?: throw IllegalStateException()).openPage(index)).also { page = it }
    }

    private fun measure(sight: Sight, reply: Parcel) {
        val (width, height) = sight.width.toFloat() to sight.height.toFloat()
        val sheet = if (sight is Picture) Sheet(width, height, Box(0f, 0f, width, height)) else {
            val scale = min(200f / width, 400f / height)
            val (w, h) = pixels(width, scale) to pixels(height, scale)
            val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            small.eraseColor(Color.WHITE)
            sight.render(small, scale, 0f, 0f)
            val shades = IntArray(w * h)
            small.getPixels(shades, 0, w, 0, 0, w, h)
            small.recycle()
            for (i in shades.indices) shades[i] = shades[i].let { (Color.red(it) + 2 * Color.green(it) + Color.blue(it)) / 4 }
            sheet(width, height, shades, w, h)
        }
        reply.writeNoException()
        sheet.ink.run { floatArrayOf(sheet.width, sheet.height, left, top, right, bottom) }.forEach(reply::writeFloat)
    }

    /** Only a part of the page, a little larger than the screen. */
    private fun draw(sight: Sight, data: Parcel, reply: Parcel) {
        val scale = data.readFloat()
        val (left, top) = data.readFloat() to data.readFloat()
        val (w, h) = data.readInt() to data.readInt()
        val into = tile?.takeIf { it.width == w && it.height == h } ?: run {
            tile?.recycle()
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { tile = it }
        }
        into.eraseColor(Color.WHITE)
        sight.render(into, scale, left, top)
        reply.writeNoException()
        into.writeToParcel(reply, 0)
    }

    override fun onDestroy() {
        stopped = true
        page?.page?.close()
        page = null
        pdf?.close()
        pdf = null
        picture?.close()
        picture = null
        tile?.recycle()
        tile = null
    }
}

/** Reading moves the place in a file for everyone who has it open. */
private fun <T> ParcelFileDescriptor.rewound(use: (java.io.FileDescriptor) -> T): T {
    android.system.Os.lseek(fileDescriptor, 0, android.system.OsConstants.SEEK_SET)
    return use(fileDescriptor)
}
