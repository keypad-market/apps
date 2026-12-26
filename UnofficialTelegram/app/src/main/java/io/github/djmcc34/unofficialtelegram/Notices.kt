package io.github.djmcc34.unofficialtelegram

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import org.drinkless.tdlib.TdApi

/** Instead of minutes: the connection stays open. */
const val ALWAYS = -1
const val CHAT = "chat"

private const val MESSAGES = "messages"
private const val QUIET = "quiet"
private const val CONNECTED = Int.MAX_VALUE // TDLib counts its groups up from 1

/** Tells about new messages while the app isn't on the screen. Off unless the owner turns it on. */
object Notices {
    private var news = News()

    private fun saved(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    /** Minutes between two checks, 0 for off, or [ALWAYS]. */
    fun every(context: Context) = saved(context).getInt("every", 0)

    fun set(context: Context, minutes: Int) {
        saved(context).edit().putInt("every", minutes).apply()
        if (minutes != ALWAYS) context.stopService(Intent(context, ConnectedService::class.java))
        if (minutes == 0) {
            manager(context).cancelAll()
            context.getSystemService(AlarmManager::class.java).cancel(alarm(context))
        }
        resume(context)
        Telegram.noticesChanged()
    }

    /** Nothing about the account may stay after logging out. */
    fun forget(context: Context) {
        news = News()
        if (every(context) != 0) set(context, 0)
    }

    private fun alarm(context: Context) =
        PendingIntent.getBroadcast(context, 0, Intent(context, CheckReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)

    /** Plans the next check. Android drops the plan when the phone is switched off or the app is stopped by force. */
    fun resume(context: Context) {
        val every = every(context)
        if (every == 0) return
        if (every == ALWAYS) try {
            context.startForegroundService(Intent(context, ConnectedService::class.java))
        } catch (_: IllegalStateException) {
            // Android 12 and later refuse this from the background without the owner's permission. The next alarm or opening the app tries again.
        }
        // An open connection needs a sign of life: Telegram hangs up after 135 seconds without one, and a sleeping phone sends none by itself.
        val at = SystemClock.elapsedRealtime() + (if (every == ALWAYS) 2 else every) * 60_000L
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(context))
        else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(context))
    }

    /** Without this, Android lets an app that is seldom opened wake up only once an hour. */
    @SuppressLint("BatteryLife") // Google Play's rule; the owner has just asked for it, and it isn't in Google Play
    fun askAndroid(context: Activity) {
        if (Build.VERSION.SDK_INT >= 33) context.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        if (context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) return
        try {
            context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
        } catch (_: ActivityNotFoundException) {
            // Then the checks come later when the phone sleeps.
        }
    }

    /** TDLib decides what is worth a notice: nothing from muted chats, and it takes back what was read elsewhere. */
    fun apply(context: Context, update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateActiveNotifications -> news.start(update)
            is TdApi.UpdateNotification -> if (news.change(update)) refresh(context, update.notificationGroupId)
            is TdApi.UpdateNotificationGroup -> {
                news.apply(update)
                val new = update.addedNotifications.isNotEmpty() && !Telegram.visible
                if (new) show(context, update.notificationGroupId, update.notificationSoundId != 0L && update.addedNotifications.any { !it.isSilent })
                else refresh(context, update.notificationGroupId)
            }
        }
    }

    /** Changes a notice that is still there. */
    private fun refresh(context: Context, id: Int) {
        if (manager(context).activeNotifications.any { it.id == id }) show(context, id, false)
    }

    private fun show(context: Context, id: Int, sound: Boolean) {
        val group = news[id] ?: return manager(context).cancel(id)
        val chat = Telegram.chats[group.chatId]?.takeIf(Telegram.chats::canShow) ?: return
        val lines = group.lines(Telegram.chats)
        if (lines.isEmpty()) return
        val open = Intent(context, MainActivity::class.java).putExtra(CHAT, chat.id)
        manager(context).notify(id, builder(context, if (sound) MESSAGES else QUIET, open, id)
            .setContentTitle(Telegram.chats.name(chat) + if (group.total > 1) " (${group.total})" else "")
            .setContentText(lines.last())
            .setStyle(Notification.BigTextStyle().bigText(lines.takeLast(5).joinToString("\n")))
            .setWhen(group.date * 1000L)
            .setShowWhen(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .build())
    }

    private fun builder(context: Context, channel: String, open: Intent, code: Int): Notification.Builder {
        manager(context).createNotificationChannels(listOf(
            NotificationChannel(MESSAGES, context.getString(R.string.new_messages), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(QUIET, context.getString(R.string.without_sound), NotificationManager.IMPORTANCE_LOW),
        ))
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentIntent(PendingIntent.getActivity(context, code, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    /** Android wants this one to be there as long as the connection stays open. */
    fun connected(context: Context): Notification = builder(context, QUIET, Intent(context, MainActivity::class.java), 0)
        .setContentTitle(context.getString(R.string.every_always))
        .setContentText(context.getString(R.string.connected_why))
        .build()
}

/** Keeps the app running while the connection stays open. */
class ConnectedService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(CONNECTED, Notices.connected(this))
        if (Notices.every(this) == ALWAYS) Telegram.start(this) else stopSelf()
        return START_STICKY
    }
}

/** Android calls this for each check, and after the phone was switched on or the app was updated. */
class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Notices.every(context) == 0) return
        Notices.resume(context)
        if (intent.action != null) return
        val rest = goAsync() // the phone stays awake until this is finished
        Telegram.start(context)
        Telegram.check(rest::finish)
    }
}
