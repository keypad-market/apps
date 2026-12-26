package io.github.djmcc34.ziptie

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import java.io.File
import java.io.InputStream
import java.util.BitSet
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val START = 1
private const val STOP = 2

/** Runs unpack.c in a process of its own, without any rights. It is handed one open file and one pipe. */
class UnpackService : Service() {
    private external fun unpack(from: Int, to: Int, wanted: ByteArray)
    private external fun stop()

    private val thread = Executors.newSingleThreadExecutor()

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                START -> {
                    val from = ParcelFileDescriptor.CREATOR.createFromParcel(data)
                    val to = ParcelFileDescriptor.CREATOR.createFromParcel(data)
                    val wanted = data.createByteArray() ?: ByteArray(0)
                    thread.execute {
                        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                        from.use { to.use { unpack(from.fd, to.fd, wanted) } }
                    }
                }
                STOP -> stop()
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }
    }

    override fun onCreate() {
        super.onCreate()
        System.loadLibrary("ziptie")
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        stop()
        thread.shutdown()
    }
}

/** The app's side of [UnpackService]. */
class Unpacker(private val context: Context) {
    @Volatile private var working: IBinder? = null

    fun open(file: File): Archive = WireArchive { start(file, it) }

    /** From any thread: ends what the other process is doing. */
    fun stop() {
        working?.let { send(it, STOP) {} }
    }

    private fun start(file: File, wanted: BitSet): InputStream {
        val answer = CompletableFuture<IBinder>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(at: ComponentName, binder: IBinder) {
                answer.complete(binder)
            }

            override fun onServiceDisconnected(at: ComponentName) = Unit // the pipe ends, which says the same
        }
        context.bindService(Intent(context, UnpackService::class.java), Context.BIND_AUTO_CREATE, Runnable::run, connection)
        try {
            val binder = try {
                answer.get(20, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                throw Trouble(Why.DIED)
            }
            val (from, to) = ParcelFileDescriptor.createPipe()
            to.use {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { archive ->
                    val sent = send(binder, START) {
                        archive.writeToParcel(it, 0)
                        to.writeToParcel(it, 0)
                        it.writeByteArray(wanted.toByteArray())
                    }
                    if (!sent) {
                        from.close()
                        throw Trouble(Why.DIED)
                    }
                }
            }
            working = binder
            return object : ParcelFileDescriptor.AutoCloseInputStream(from) {
                private var closed = false

                override fun close() {
                    super.close()
                    if (closed) return
                    closed = true
                    stop()
                    working = null
                    context.unbindService(connection)
                }
            }
        } catch (e: Exception) {
            context.unbindService(connection)
            throw e
        }
    }

    private fun send(to: IBinder, code: Int, write: (Parcel) -> Unit): Boolean {
        val data = Parcel.obtain()
        return try {
            write(data)
            to.transact(code, data, null, IBinder.FLAG_ONEWAY)
        } catch (_: RemoteException) {
            false
        } finally {
            data.recycle()
        }
    }
}
