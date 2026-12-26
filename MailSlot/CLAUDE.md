# Mail Slot

Read STATUS.md first: what works, what is next, known problems. docs/notes.md has what was looked up about Angus Mail, Gmail and Yahoo.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- An optimized test copy, signed with the debug key and with the fake account: `gradlew assembleRelease -PfakeServer`
- Fake mailbox: start GreenMail (docs/notes.md), run `python tools/fakemail.py`, then `adb reverse tcp:3143 tcp:3143` and `adb reverse tcp:3025 tcp:3025` (sending), and add a
  "Fake" account with address `test` and password `pw`
- Certificates, on the phone: `gradlew assembleDebugAndroidTest`, install both APKs, then
  `adb shell am instrument -w io.github.djmcc34.mailslot.test.test/androidx.test.runner.AndroidJUnitRunner`

- Run the timed check now, with the app closed: `adb shell cmd jobscheduler run -f io.github.djmcc34.mailslot.test 1`

## File map: MainView.kt
- Mail: which account and folder is shown, refreshing, loading older mail, searching, opening a message, downloading and opening files
- Writing and deleting: write, reply, drafts, how sending ended, moving to the Trash
- Keys: what each key does in the list and in a message, scrolling
- Menus: menu, folders, accounts, settings, links
- Drawing: laying out a message, the list, the message, the status strip
