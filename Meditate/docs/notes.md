# Bell sound
`res/raw/bell.ogg` was synthesized for this app (decaying sine partials), so it has no third-party license.
# Ringing with the flip closed
`AlarmManager.setAlarmClock` wakes the phone at the exact time, even in Doze. `BellReceiver` holds the broadcast
open (`goAsync`) until the bell ends, which keeps the phone awake. Android 11 needs no permission for this;
Android 12+ would need SCHEDULE_EXACT_ALARM.
