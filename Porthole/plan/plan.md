# Porthole: a simple private browser for the TCL Flip 2

Built without waiting for approval, at the user's request to carry on without them. Everything here is open to change.

Version 1: Android System WebView, HTTPS only, certificate checks on. Address or search (Google),
bookmarks, pointer, zoom, full screen video, optional PIN, nothing kept after closing except cookies of chosen sites.
Blocked: pop-ups, downloads, uploads, links to other apps, location, camera, microphone. Hidden in recent apps.
Ads: nothing is loaded from the addresses in `assets/ads.txt` (AdAway, CC BY 3.0, fetched 2026-12-28; it does
not update itself). A page's own ads still show, sponsored search results
included.

| Key | On a page | Full screen video | Start screen |
|---|---|---|---|
| D-pad | move pointer (scrolls at the edge) | move pointer | choose |
| OK | press / play | press | open |
| 2 / 8 | scroll up / down | | type |
| * | zoom: normal, bigger, whole page | turn sideways | type |
| 4 / 6 | | back / on 10 s | type |
| 5 | | play / pause | type |
| Soft keys | menu | menu | menu |
| Back | page before, then start screen | leave full screen | close and clear |

Menu on a page: Address and bookmarks, Bookmark this page, Reload, Stay signed in, Close and clear, Help.

Left out: tabs, history, downloads, uploads, settings screen.

Known limits
- Closing means Close and clear, or Back from the start screen. Home or End only leave it running.
- "Stay signed in" keeps a site's cookies. A site that keeps your sign-in some other way will sign you out.
- Forgot the PIN: `adb shell pm clear io.github.djmcc34.porthole` (the phone's own app info page crashes).

Pictures: `screens.png` (start, page, menu), `icon.png`.

## Look and address box

Light, like Chromium: address bar with a lock and ⋮ on top, a thin blue loading line, messages in a dark strip
at the bottom. Point at the bar and press OK for a new address; at ⋮ for the menu. While typing, the list offers
`name.com`, `name.org`, a search (also what OK on the keypad does), images or videos, all on Google: OK to finish the word, down, OK.
