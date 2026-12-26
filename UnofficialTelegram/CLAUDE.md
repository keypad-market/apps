# Unofficial TG for Keypads

Read STATUS.md first: what works, what is next, known problems. docs/notes.md has what was looked up about Telegram and TDLib.

- tdlib/out isn't in git. If it is missing, build TDLib first: see STATUS.md
- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- Optimized copies, signed with the debug key and with their own data: `gradlew assembleRelease -Pcopy=demo` (made-up chats, no connection; any
  number, code 12345, password demo), `-Pcopy=test` (Telegram's test servers), `-Pcopy=real` (the owner's own account)
- Never look at the owner's chats: no screenshots, logs or database of the real copy. Never read or print the values in local.properties

## Files
- Telegram.kt: the connection to TDLib, on the main thread. Demo.kt plays TDLib in the demo copy
- Chats.kt: which chats are shown, and the loaded part of the open chat. Content.kt: the words for every kind of message. Both without Android
- MainActivity.kt: the steps of the login. LoginView.kt: first screen and QR code. AskForm.kt: number, code, password and search words
- Notices.kt: notifications, the timer (CheckReceiver) and the always open connection (ConnectedService). News.kt: what TDLib wants to be told,
  without Android. Telegram.check opens the connection for one check
- WriteBox.kt: the box at the bottom of a chat, its draft and sending. It lies over MainView, which keeps its messages above it
- Sheet.kt: what OK on a message opens, with emojis, "Open photo" or "Play", and "Reply"
- MediaView.kt: one photo or voice message. SearchView.kt: what was found. MainView shows one of these over itself at a time (`over`)
- src/demo/assets: a made-up photo and voice message, only in the demo copy
- MainView.kt: the chat list and one chat. Screen.kt: what the drawn screens share. Vault.kt: the database's password in Android's Keystore

## Testing with adb
- The T9 keyboard loses keys that come within milliseconds: one `input keyevent` for each digit. `input text` is fine
- After OK in a field that then disappears, the keyboard swallows the next press of OK, and only its release arrives (SearchView.onKeyUp)

## File map: MainView.kt
- Keys: what each key does, the menu, settings
- Searching: asking for words, opening what was found
- The list of chats: moving, opening and closing a chat, drawing the list
- One chat: OK on a message, reply, delete, send again, moving, laying out and drawing messages
- Drawing: the whole screen with its bars
