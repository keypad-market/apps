# Looked up

## Test accounts are gone (2026-12-25)
- core.telegram.org/api/auth still describes made-up numbers 99966XYYYY with the code XXXXX. Every code is refused: PHONE_CODE_INVALID
- levlam (TDLib), 2026-01-05 and 01-06, github.com/tdlib/td/issues/3083: switched off because of abuse. An account on the test servers now
  needs a real number and an official app (iOS debug menu, or the Android beta)
- People there also report bans while testing with accounts on the real servers

## TDLib 1.8.73
- setAuthenticationPhoneNumber is refused after requestQrCodeAuthentication. The app destroys the unfinished login and starts again
- updateDeleteMessages with from_cache only means that TDLib forgot them to save memory
- setNetworkType(networkTypeNone) closes the connection, with any type it opens again
- optimizeStorage: without file types it skips thumbnails, profile photos, stickers and wallpapers. Immunity is 1 hour unless given
- searchMessages pages with next_offset ("" is the end), searchChatMessages with next_from_message_id (0 is the end)
- downloadFile with synchronous=true answers when it is finished; updateFile tells the progress. Source: td_api.tl of the commit in STATUS.md
- Notifications: off until the option notification_group_count_max (0 to 25) is set. TDLib then skips muted chats and takes back what was read
  elsewhere. updateHavePendingNotifications tells when it is still fetching. While you use another device it holds a new
  message back for 30 s; an app can't change that
- Without "online" it sends a ping after 60 s and the server hangs up after 135 s. Its clock counts sleep (CLOCK_BOOTTIME), its timers don't, so
  after a sleep any request is needed to make it look
- The option "online" decides whether others see you online

## Timers on Android 11
- `adb shell dumpsys alarm` on this phone: an app that is seldom opened gets 10, then 2, then 1 alarm an hour, and in deep sleep one per 9 minutes with
  10 s of network. Apps the owner lets run in the background (REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) have none of these limits
- A receiver may work for 60 s after goAsync, and the phone stays awake meanwhile
