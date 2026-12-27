package io.github.djmcc34.clamshell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient

/** The one session. It lives as long as its shell does, also when the screen is closed. */
object Shell {
    interface Watcher {
        fun changed()
        fun ended()
    }

    var session: TerminalSession? = null
        private set
    var watcher: Watcher? = null
    val running get() = session?.isRunning == true

    fun start(context: Context, linux: Linux): TerminalSession {
        val app = context.applicationContext
        val environment = if (linux.installed) linux.environment() else linux.androidEnvironment()
        val command = if (linux.installed) linux.command("$THEIR_FILES/usr/bin/login") else arrayOf("/system/bin/sh")
        linux.forgetFolder()
        val new = TerminalSession(command[0], linux.home.path, command, environment.map { "${it.key}=${it.value}" }.toTypedArray(), 1000, Client(app))
        session = new
        app.startForegroundService(Intent(app, SessionService::class.java))
        return new
    }

    private class Client(private val app: Context) : TerminalSessionClient {
        private val clipboard get() = app.getSystemService(ClipboardManager::class.java)
        override fun onTextChanged(changedSession: TerminalSession) { watcher?.changed() }
        override fun onColorsChanged(session: TerminalSession) { watcher?.changed() }
        override fun onSessionFinished(finishedSession: TerminalSession) {
            if (finishedSession !== session) return
            app.stopService(Intent(app, SessionService::class.java))
            watcher?.ended()
        }
        override fun onCopyTextToClipboard(session: TerminalSession, text: String) = clipboard.setPrimaryClip(ClipData.newPlainText(null, text))
        // A program, maybe on another computer, can ask for the clipboard. It isn't told what is on it.
        override fun onPasteTextFromClipboard(session: TerminalSession) = Unit
        override fun onTitleChanged(changedSession: TerminalSession) = Unit
        override fun onBell(session: TerminalSession) = Unit
        override fun onTerminalCursorStateChange(state: Boolean) = Unit
        override fun getTerminalCursorStyle(): Int? = null
        override fun logError(tag: String, message: String) = Unit
        override fun logWarn(tag: String, message: String) = Unit
        override fun logInfo(tag: String, message: String) = Unit
        override fun logDebug(tag: String, message: String) = Unit
        override fun logVerbose(tag: String, message: String) = Unit
        override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) = Unit
        override fun logStackTrace(tag: String, e: Exception) = Unit
    }
}

/** Does nothing itself. It keeps Android from stopping the app while a session is open, and shows that one is. */
class SessionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("session", getString(R.string.open_session), NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "session")
            .setSmallIcon(R.drawable.ic_session)
            .setContentTitle(getString(R.string.open_session))
            .setContentText(getString(R.string.open_session_text))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build())
        if (!Shell.running && Shell.session?.emulator != null) stopSelf() // it ended while the service was starting
        return START_NOT_STICKY
    }
}
