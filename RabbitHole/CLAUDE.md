# Rabbit Hole

A light, unofficial reader for Wikipedia on the TCL Flip 2. Read STATUS.md first. The rules for all apps are in ../NEW-APPS.md; docs/notes.md has
Wikimedia's rules and what was found out about their answers.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`. The tests read real answers in app/src/test/resources/answers and
  write what the parser made of them to app/build/dump, which is the quickest way to judge a change in the parser
- An optimized copy for trying on the phone, signed with the debug key: `gradlew assembleRelease -PtestCopy` (same ID as the debug build)
- Bad connections: tools/bad_connection.py, with the debug build only
- New language list: `python tools/make_languages.py`
- ../Shared is a module that other apps also build in: SearchView.kt, RowsView.kt (the list screen) and Dialogs.kt

Plain Kotlin with tests: Json.kt, Html.kt, Article.kt (page to blocks), Wiki.kt (addresses and answers), Store.kt (saved articles, cache, lists).
Net.kt: the only connection. Laid.kt: blocks to lines on the screen. ReaderView.kt: scrolling and links. MainActivity.kt: what happens, the back stack.

Never weaken: HTTPS only; the user agent names the app and its web page, never a person; at most 3 questions at once and none in the background; pictures only when
asked for; the cache never removes saved articles; the source and license below every article; nothing that makes it look official.
