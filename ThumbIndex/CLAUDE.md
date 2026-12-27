# Thumb Index

An offline English dictionary and thesaurus for the TCL Flip 2. Read STATUS.md first. The rules for all apps are in ../NEW-APPS.md.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`. The tests read the real dictionary
- An optimized copy for trying on the phone, signed with the debug key: `gradlew assembleRelease -PtestCopy` (same ID as the debug build)
- New dictionary: `python tools/make_dictionary.py CACHE_FOLDER` writes assets/dictionary.bin. The format is described in the script; if it
  changes, raise the version in the header and in Dictionary.kt. `fold` and `base_forms` exist in both and must stay the same
- tools/not_word_of_the_day.txt: words that are never the word of the day. A new list changes which word belongs to which day
- ../Shared is a module that other apps also build in: RowsView.kt (the list screen), SearchView.kt (the search box) and Dialogs.kt

Plain Kotlin with tests: Dictionary.kt (search, spelling, base forms, articles), Shelf.kt (history and favorites).
ArticleView.kt: an article and its word cursor. WordsView.kt: history and favorites.
MainActivity.kt: what happens, the pages that Back returns to, the search thread, dialogs.

Never weaken: the dictionary is read in place and never loaded whole (noCompress in app/build.gradle.kts); no permissions; rude words are found
when typed in full but never suggested first or picked as word of the day.
