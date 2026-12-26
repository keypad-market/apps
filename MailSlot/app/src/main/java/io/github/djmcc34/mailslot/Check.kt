package io.github.djmcc34.mailslot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread

private const val JOB = 1
private const val CHANNEL = "mail"
private const val COUNT = "count"
private const val MAX_REFUSED = 3
const val ACCOUNT = "account"

/** What came in since [known] was fetched. Nothing if there is nothing to compare with. */
fun newMail(known: Listing, fresh: Listing): List<Header> {
    if (known.validity != fresh.validity) return emptyList()
    val last = known.headers.maxOfOrNull { it.uid } ?: 0
    return fresh.headers.filter { it.uid > last && !it.seen }
}

/** The timed check. Off unless the owner turns it on. */
class Check(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val notices = context.getSystemService(NotificationManager::class.java)

    /** Minutes, or 0 for off. */
    var every: Int
        get() = prefs.getInt("every", 0)
        set(value) {
            prefs.edit().putInt("every", value).remove("refused").apply()
            if (value == 0) jobs.cancel(JOB) else schedule()
        }

    private fun schedule() = jobs.schedule(
        JobInfo.Builder(JOB, ComponentName(context, CheckService::class.java))
            .setPeriodic(every * 60_000L)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true) // also after the phone was switched off
            .build()
    )

    /** Android drops the check when the app is stopped by force. */
    fun resume() {
        if (every > 0 && jobs.getPendingJob(JOB) == null) schedule()
    }

    fun clearNotice(a: Account) = notices.cancel(a.id)

    fun worked() = prefs.edit().remove("refused").apply()

    /** Knocking with a wrong password all day could get the account locked, so stop after a few times. */
    fun refused(a: Account) {
        val times = prefs.getInt("refused", 0) + 1
        prefs.edit().putInt("refused", times).apply()
        if (times < MAX_REFUSED) return
        every = 0
        notice(a, context.getString(R.string.check_stopped), context.getString(R.string.check_refused, a.service.title), 0)
    }

    fun arrived(a: Account, new: List<Header>) {
        if (new.isEmpty()) return
        // Counts on from a notice that is still there.
        val before = notices.activeNotifications.firstOrNull { it.id == a.id }?.notification?.extras?.getInt(COUNT) ?: 0
        val count = before + new.size
        val h = new.first()
        val text = h.from.ifEmpty { context.getString(R.string.unknown_sender) } + ": " + h.subject.ifEmpty { context.getString(R.string.no_subject) }
        notice(a, context.getString(R.string.unread, a.service.title, count), text, count)
    }

    private fun notice(a: Account, title: String, text: String, count: Int) {
        notices.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.new_mail), NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(context, MainActivity::class.java).putExtra(ACCOUNT, a.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        notices.notify(a.id, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_mail)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setExtras(Bundle().apply { putInt(COUNT, count) })
            .setContentIntent(PendingIntent.getActivity(context, a.id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build())
    }
}

/** Android starts this for each check. A check that fails is not repeated; the next one comes soon enough. */
class CheckService : JobService() {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        val accounts = Accounts(this).run { all.map { it to password(it) } }
        if (MainActivity.visible || accounts.isEmpty()) return false
        val cache = Cache(filesDir.resolve("mail"))
        val check = Check(this)
        stopped = false
        thread {
            for ((a, password) in accounts) {
                if (stopped) break
                val result = runCatching {
                    val server = Server(a, password ?: return@runCatching null)
                    try {
                        server.refresh(Box.INBOX, cache.list(a, Box.INBOX))
                    } finally {
                        server.close()
                    }
                }
                main.post { finish(a, result, cache, check) }
            }
            main.post { jobFinished(params, false) }
        }
        return true
    }

    /** On the main thread, like removing an account, so that nothing is saved for one that is gone. */
    private fun finish(a: Account, result: Result<Listing?>, cache: Cache, check: Check) {
        // While the app is on the screen, it looks after its lists itself.
        if (MainActivity.visible || Accounts(this).all.none { it.id == a.id }) return
        result.exceptionOrNull()?.let { if (problem(it) == Problem.SIGN_IN) check.refused(a) }
        val fresh = result.getOrNull() ?: return
        check.worked()
        val new = newMail(cache.list(a, Box.INBOX), fresh)
        cache.save(a, Box.INBOX, fresh)
        check.arrived(a, new)
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return false
    }
}
