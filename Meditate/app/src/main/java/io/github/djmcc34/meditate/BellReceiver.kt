package io.github.djmcc34.meditate

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.SystemClock
import android.util.Log

/** Wakes up for each bell. The only place that finishes a session on time, screen on or off. */
class BellReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        val session = store.session ?: return
        if (!session.running) return
        val now = SystemClock.elapsedRealtime()
        Log.i("Meditate", "alarm at ${session.elapsed(now)} of ${session.length} ms, next bell in ${session.untilBell(now)} ms")
        val bell = session.takeBell(now)
        if (bell == Bell.END) {
            store.finish(session.length)
        } else {
            store.session = session
            schedule(context, session)
        }
        if (bell == Bell.NONE) return
        // The phone stays awake until finish(), so the bell isn't cut off with the flip closed.
        val pending = goAsync()
        ring(context, bell) { pending.finish() }
    }

    companion object {
        /** Kept so the bell isn't garbage collected while it plays. */
        private var player: MediaPlayer? = null

        /**
         * An alarm clock alarm is exact even in Doze, and still works if the app has been killed.
         * shortcut: needs no permission on Android 11, add SCHEDULE_EXACT_ALARM to run on 12 and up
         */
        fun schedule(context: Context, session: Session?) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val ring = PendingIntent.getBroadcast(
                context, 0,
                Intent(context, BellReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                PendingIntent.FLAG_IMMUTABLE,
            )
            if (session == null || !session.running) return alarms.cancel(ring)
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            val at = System.currentTimeMillis() + session.untilBell(SystemClock.elapsedRealtime())
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, open), ring)
        }

        /** Uses the alarm volume, so silent mode doesn't mute it. Interval bells are higher and shorter. */
        fun ring(context: Context, bell: Bell, onDone: () -> Unit = {}) {
            val sound = Store(context).sound
            if (sound == 0) return onDone()
            player?.release()
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val session = context.getSystemService(AudioManager::class.java).generateAudioSessionId()
            val bellPlayer = MediaPlayer.create(context.applicationContext, R.raw.bell, attributes, session) ?: return onDone()
            player = bellPlayer
            val volume = if (sound == 1) 0.35f else 1f
            bellPlayer.setVolume(volume, volume)
            bellPlayer.setOnCompletionListener {
                it.release()
                if (player === it) player = null
                onDone()
            }
            if (bell == Bell.INTERVAL) bellPlayer.playbackParams = PlaybackParams().setSpeed(1.5f).setPitch(1.5f)
            bellPlayer.start()
        }
    }
}
