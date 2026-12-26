package io.github.djmcc34.dogear

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import java.io.File
import java.util.concurrent.Executors

/**
 * The connection to [FileService], and a thread to wait for its answers on. After the other process ended, [onLost] is called;
 * Android starts it again then, and [onReady] comes once more.
 */
class Link(private val context: Context, private val onReady: Link.(IBinder) -> Unit, private val onLost: Link.() -> Unit) {
    private val thread = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var closed = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(at: ComponentName, binder: IBinder) {
            if (!closed) onReady(binder)
        }

        override fun onServiceDisconnected(at: ComponentName) {
            if (!closed) onLost()
        }
    }

    init {
        context.bindService(Intent(context, FileService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    fun <T> background(job: () -> T?, failed: (Exception) -> Unit, ready: (T) -> Unit) {
        if (closed) return
        thread.execute {
            val (result, error) = try {
                job() to null
            } catch (e: Exception) { // it comes from the other process
                null to e
            }
            main.post {
                if (closed) return@post
                if (error != null) failed(error) else if (result != null) ready(result)
            }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        context.unbindService(connection)
        thread.shutdown()
    }
}

fun <T> IBinder.call(code: Int, write: (Parcel) -> Unit, read: (Parcel) -> T): T {
    val data = Parcel.obtain()
    val reply = Parcel.obtain()
    try {
        write(data)
        transact(code, data, reply, 0)
        reply.readException()
        return read(reply)
    } finally {
        data.recycle()
        reply.recycle()
    }
}

/** Lets the other process do one thing. */
fun serve(context: Context, what: (IBinder) -> Unit, failed: (Exception?) -> Unit, ready: () -> Unit) = Link(context, { binder ->
    background({ what(binder) }, {
        close()
        failed(it)
    }) {
        close()
        ready()
    }
}, {
    close()
    failed(null)
})

/** Opens two files for the other process, which has no right to open any itself. */
fun give(from: File, to: File, use: (ParcelFileDescriptor, ParcelFileDescriptor) -> Unit) =
    ParcelFileDescriptor.open(from, ParcelFileDescriptor.MODE_READ_ONLY).use { a ->
        val mode = ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
        ParcelFileDescriptor.open(to, mode).use { b -> use(a, b) }
    }
