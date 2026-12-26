# Unofficial TG for Keypads: status

A small Telegram client for the TCL Flip 2, using TDLib. The request is in ../prompt-telegram.txt, the rules are in ../NEW-APPS.md.

## Where we are
Version 1.0 is in Keypad Market since 2026-12-26 (tag unofficialtg-1.0), signed with the key of the other apps
(../release-apps-9/sign-unofficialtg.cmd). Its notes are in ../unofficialtg-1.0-release.
Next: a day off the charger, to replace the estimated costs of notifications in the app with measured ones (version 1.1).

## What works
- Login with a QR code or a number, the code, the two-step password; wrong answers are explained and what you typed stays
- Chats and groups with unread counts, 400 messages back and forth, very long messages, every kind of message has words
- Read marks only for messages whose end was on the screen. Opens at the first unread message
- Writing: OK takes the T9 word, then sends. Unsent text stays with the chat as Telegram's own draft, also when the app is closed. Reply, new
  line. A chat without unread messages opens in the box, else at the first unread message. What Telegram refuses says why, and OK sends it again
- Reactions: seen below each message, one can be given or taken back. "Reply" is chosen beforehand, so that OK pressed twice sends nothing
  (in a group where you may only react, the first emoji is). Only emojis that need no Premium are offered
- Photos and voice messages are downloaded when opened, with a percentage; Back stops the download. OK shows a photo larger, the arrows move
  over it. A voice message pauses when the app leaves the screen. Self-destructing ones are named and can't be opened
- Search: everywhere (chat names and messages) or in one chat. Back goes from a message to the results. It says how many weren't shown
- At most 100 MB of photos and voice messages: above that, the ones not looked at for the longest time go, down to 75 MB. Settings shows the space
  used and can clear it
- Deleting asks first, "No, keep it" is chosen, and says whether it disappears for others. Groups where you may not write say so
- Others see "typing" only while you type
- Leaving the app closes the connection after 5 seconds, or up to a minute later while a message is still being sent. Logging out empties the phone
- Notifications, off until turned on in Settings: one for each chat, with the last 5 messages. Muted chats, channels and bots give none, silent
  messages make no sound. They disappear when the message is read, here or elsewhere. Checking doesn't show you as online or mark anything as read
- A check opens the connection, waits for 3 s of silence and closes it, after 45 s at the latest. Always connected: Android shows a notice for it,
  and every 2 minutes the phone wakes up for a sign of life
- TDLib's database is encrypted, its password is in Android's Keystore. TDLib's log is off

## Decided by the owner
- Name: Unofficial TG for Keypads, under the icon "Unofficial TG". Telegram's form for the api_id refused "Telegram" in the name. The folder and
  the ID keep "unofficialtelegram"
- Docker Desktop may be used for the build tools; nothing is installed on the PC itself
- Chats with bots are left out, like channels: TDLib's docs say they can carry sponsored messages too

- OK on a message opens a sheet with emojis and "Reply", like in the phone's own text app
- Writing happens in a box at the bottom of the chat, like in most chat apps, not on a screen of its own (docs/mockups.png still shows that)

## Proposed, not decided
- ID io.github.djmcc34.unofficialtelegram (nobody sees it)
- The look and the keys below, the icon in docs/mockups.png, the library packed in the APK

## Plan for version 1
- First screen: uses the Telegram API, not the official app. Log in with a QR code or a phone number, then the two-step password
- Chats: private chats and groups with unread counts. The last line says how many channels and bots aren't shown
- A chat: text, photos and voice messages with their size or length, downloaded only with OK. Anything else is named: "Sticker: can't be
  shown here". Self-destructing photos are named too and never opened, and messages Telegram removes disappear
- Messages are marked read when they are really on the screen, and typing is sent while typing, like in the official apps
- Write, reply, delete, search, settings (space used, clear cache, notifications in step 5), log out, help. Unsent text is kept per chat
- Left out: calls, stories, stickers, secret chats, new accounts, channels, bots, sending photos and voice messages, editing, forwarding

| Key | Chats | The messages | The box | Questions and menus |
|---|---|---|---|---|
| Up, Down | move | move by message, scroll long ones; Down at the end: to the box | move in the text; Up in the first line: to the messages | move |
| Left, Right | page up, down | page up, down | move in the text | |
| OK | open | sheet: open a photo or play, react, reply | take the T9 word, then send | choose |
| Back | close the app | to the chats | erase; when empty, to the chat | no, or close |
| Soft keys | menu | menu | menu: send, new line, close (the text is kept) | close the menu |
| In a photo | OK: larger or whole, arrows: move | In a voice message | OK: pause or play, Left and Right: 5 seconds | |
| 0 to 9 | | to the box; this first press isn't typed | type | |

## QR code, 2026-12-25
- A real login link from the test server is 63 characters: 33x33 squares of 6 pixels fit on the screen
- Qr.kt draws it. 606 codes and a screenshot from the phone were read back correctly with ZXing (tests only, never in the app)
- TDLib renews the link by itself, but doesn't tell when it expires

## How TDLib is built
- Commit 61f2c63ee8aa0020f00d1d937b3eefb47a466767 (version 1.8.73) from github.com/tdlib/td, with its own Android scripts
- In Docker, about 25 minutes: `docker build --output out tdlib/recipe`, then unpack libtdjni.so, Client.java and TdApi.java from
  out/tdlib.zip into tdlib/out (not in git)
- armeabi-v7a only, NDK 23.2.8568313, OpenSSL 1.1.1w (TDLib's default), Java interface, API level 26

## Telegram's rules, read 2026-12-25 (the pages show no dates)
- core.telegram.org/api/terms: the owner's list in the prompt still matches. Also: a violation is reported to the account behind the
  api_id, with 10 days to fix it; the basic features must work; any way of earning money must be named in the store
- core.telegram.org/api/obtaining_api_id: one api_id for each phone number
- core.telegram.org/api/auth: no SMS codes for unofficial apps unless Telegram enables it; about 5 login tries a day; it may ask for a
  login email
- telegram.org/tos/content-licensing: nothing from Telegram may be used for AI. No real chats in a Claude session

## Measured, 2026-12-25
An empty test app with TDLib, optimized, on Telegram's test servers, not logged in. Removed from the phone afterwards.
- APK: 10.1 MB with the library packed (15.5 MB more on the phone when unpacked), 16.9 MB unpacked. Starting is equally fast
- Memory (PSS): 45 to 47 MB. The same app without TDLib: 31 MB
- Start: screen after 0.35 to 0.45 s, TDLib ready for a phone number about 0.3 s after the app starts, connected after 0.4 s
  (1.6 s the first time)
- No processor time used in 20 s of waiting

Step 3, optimized, 2026-12-25:
- APK 10.2 MB
- Memory (PSS): 41 to 43 MB with TDLib at the login screens.
- With the owner's account: 57 MB after use, 71 MB after a fresh start, 74 MB in the background. The phone kept 305 MB available
- Start: 0.5 to 0.8 s. No processor time and no connection 9 s after leaving the app, connected again within 3 s

Step 4, optimized, 2026-12-25:
- APK 10.3 MB for real use (the demo copy is 0.13 MB larger)
- Demo copy, which runs without TDLib: 35 to 37 MB (PSS). Real copy: 64 MB just after a start and in the background,
  start 0.5 to 0.6 s, no processor time after leaving, 322 MB available. With photos open it isn't measured yet

Step 5, open connection or checks, 2026-12-25. Test servers, no account, Wi-Fi, on the charger, phone awake:
- Open connection, "online" off: contact every 60 s, 340 bytes (0.5 MB a day), about 20 ms of processor time a minute. The server hangs up after
  135 s or a bit more without a ping (SessionConnection.h), so the phone has to wake every minute or so
- Disconnecting and reconnecting while the app is still in memory: 0.7 KB, about 15 ms. With an account it is more: not measured
- Battery can't be read from Android: the maker's power_profile.xml has placeholders. Only a day off the charger will tell
- Android's limits here: light sleep 1 minute after the screen goes off; in deep sleep one alarm per 9 minutes, with 10 s of network
- Adb can't count bytes for a new app: use TrafficStats inside a test build. The phone's log holds 64 KB: save it on the PC while it runs

Notifications in the demo copy, 2026-12-26, on the charger. APK for real use 10.3 MB:
- Every 5 minutes: 02:11:12 (the app had been killed) and 02:16:12, each time the connection was closed again after 5 s. The timer survives an update
- Turning it off or logging out leaves no timer, notice or service behind
- Signed 1.0 with an account, every 5 minutes, Wi-Fi, on the charger: the first check brought a reminder from Saved Messages, in about 24 s. That is
  longer than the usual 5 s, probably because TDLib holds new messages back while another device is in use
- The costs named in the app are estimates: 1 to 10 KB for a check, and battery from what a radio usually needs. Replace them after the trial:
  `adb shell dumpsys batterystats --charged <package>` gives bytes and battery use for one app, without any chats

## Privacy check before publishing, 2026-12-26
- The APK holds no name, email, path or serial number of the owner. It does hold the api_id and api_hash: every Telegram app has to, and anyone
  can take them out. They were never in git
- The app talks to Telegram's servers. If that takes more than 5 s, TDLib asks Google, Cloudflare or Microsoft for other addresses. The
  requests hold nothing about the account, but they do show the phone's internet address
- STATUS.md, CLAUDE.md and docs go public with ../publish-source.sh: write nothing about the owner's accounts or phones in them

## Not tested
- Notifications with an account: only one check so far. Its data and battery, messages from other people, mobile data. The phone asleep, switched off and on, or
  with "Deny" chosen when Android asks. Whether an open connection survives sleep. Android 12 and later
- Real photos, voice messages and search results, real download speed, the 100 MB limit really being reached (the demo only counts and empties)
- A call or another app's sound during a voice message
- Writing, reacting and deleting on Telegram's real servers, writing without a network (the message waits until the app is open and connected again)
- Losing the network while the app is open, mobile data, battery, hours of running
- Logging out without a connection, codes by email

## Known problems
- Notifications: while you use Telegram on another device, TDLib holds a new message back for up to 30 s. Incoming calls give no notification
- Leaving within seconds after a start can leave 1 or 2 idle connections open until the app is opened again. TDLib keeps them as spares and
  forgets to close them without a network (ConnectionCreator::client_loop). No processor time was used meanwhile
- Hidden links and spoilers in a text are shown as plain text
- Custom emoji reactions are only called "special emoji"
- A message can't be edited, only deleted
- "Message with a page layout" is a new kind of message that the app only names

## Phone, 2026-12-25
- 916 MB RAM, about 340 MB available, 420 MB of 687 MB swap in use, 10 GB storage free
