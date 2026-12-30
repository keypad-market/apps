# Porthole

Private browser for the TCL Flip 2. House rules: ../NEW-APPS.md. Plan and keys: plan/plan.md. Only INTERNET permission.

Opens http and https links from other apps (1.1). With a PIN set, the link waits until the PIN is right;
loading takes several seconds on the phone, so wait before judging a test.

## The phone
- Android System WebView is 83.0.4103.120 (2020) and can't be updated by us. Check new web features against it.
- Video (measured 2026-12-28): 360p and 720p MP4 and YouTube 360p play at 30 fps; a few frames drop at the start.
- T9 (dumbtt9) in the address box is multi-tap letters; `1` opens a symbol grid (a dot is 1, right, OK).
- Pages with no phone layout are laid out at screen width (`useWideViewPort` off), not shrunk from 980.
- The mouse wheel scrolls up and down but not sideways: sideways uses `scrollBy`.
- Too new for WebView 83: GitHub comes out unstyled.
- Cloudflare's "Performing security verification" never finishes on this WebView (seen on w3.org; allowing
  third-party cookies and dropping `wv` made no difference, nor did a bare WebView with none of our rules).
  Edge Beta 149 and a trial on Mozilla's engine pass it. See docs/notes.md.
- Search, images and videos are Google, the user's choice (web 3 s, images 6 s, videos 4 s; full DuckDuckGo
  12-14 s). DuckDuckGo Lite was as quick but is text only.
- `*` and both soft keys reach the app (Dumb Co's mouse service does not take them).

## Testing (debug build only)
`am start -n io.github.djmcc34.porthole.test/io.github.djmcc34.porthole.MainActivity` with `--ez shots true`
(allows screenshots), `--es page test.html` (tries everything that should be blocked), `--es url https://...`,
`--ez stats true` (video frame counts in the log, tag PortholeStats).

## File map: MainActivity.kt
- Building the screens, Start screen and page
- Keys
- Pointer, scrolling, pressing, zoom
- Full screen video
- Menus, PIN
- Leaving and closing

Elsewhere: `Web.kt` (what pages may do), `Ads.kt` (ad list, pure, tested), `Clean.kt` (what is thrown away), `Address.kt`, `Bookmarks.kt` (pure, tested), `Look.kt` (colours).

The pointer moves over the whole screen; the page starts below the address bar (`pageTop`), so anything sent
to the page at the pointer subtracts it.
