package io.github.djmcc34.mailslot

import android.os.Handler
import android.os.Looper
import jakarta.mail.AuthenticationFailedException
import java.util.concurrent.Executors

/** Does one network job at a time, away from the screen, and keeps the connection for the next job. Used from the main thread. */
class Worker {
    /** A thread with its own connection. One that is stuck is left behind, so that the next job doesn't wait for it. */
    private class Lane {
        val thread = Executors.newSingleThreadExecutor()
        @Volatile var server: Server? = null
        @Volatile var left = false
        var busy = false

        fun disconnect() = thread.execute {
            server?.close()
            server = null
        }

        fun leave() {
            left = true
            server?.cancelled = true
            disconnect()
            thread.shutdown()
        }

        fun <T> attempt(account: Account, password: String, job: (Server) -> T): T {
            val old = server?.takeIf {
                it.account.service == account.service && it.account.address == account.address && it.connected
            }
            if (old != null) try {
                return job(old)
            } catch (e: Exception) {
                // Servers hang up after a while without telling. Anything else won't get better by trying again.
                if (left || problem(e) == Problem.GONE || problem(e) == Problem.NOT_SAVED) throw e
            }
            server?.close()
            val fresh = Server(account, password)
            server = fresh
            if (left) fresh.cancelled = true
            return job(fresh)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var lane = Lane()

    /** [done] gets the result or the error, unless the job was cancelled. A new job cancels the one before. */
    fun <T : Any> run(account: Account, password: String?, job: (Server) -> T, done: (T?, Throwable?) -> Unit) {
        cancel()
        val mine = lane
        mine.busy = true
        mine.thread.execute {
            var result: T? = null
            var error: Throwable? = null
            try {
                result = mine.attempt(account, password ?: throw AuthenticationFailedException(), job)
            } catch (e: Exception) {
                error = e
            } catch (e: OutOfMemoryError) {
                error = e
            }
            main.post {
                if (!mine.left) {
                    mine.busy = false
                    done(result, error)
                }
            }
        }
    }

    fun cancel() {
        if (!lane.busy) return
        lane.leave()
        lane = Lane()
    }

    /** After the job that is running now, if any. */
    fun disconnect() = lane.disconnect()
}
