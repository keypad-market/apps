# Translate

An offline translator for the TCL Flip 2: English to and from 56 languages, text only. Read STATUS.md first. The rules for all apps are in
../NEW-APPS.md; docs/notes.md has what was found out about the engine, the models and the phone.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- An optimized copy for trying on the phone, signed with the debug key: `gradlew assembleRelease -PtestCopy` (same ID as the debug build)
- New or better languages: `python tools/make_languages.py` writes assets/languages.txt anew, then build a new version
- ../Shared is a module that other apps also build in: RowsView.kt (the list screen) and Dialogs.kt

Plain Kotlin with tests: Languages.kt (the list), Download.kt, Sentences.kt, Saved.kt (history and favorites).
Engine.kt and cpp/jni.cpp: the model. cpp/README.txt says where the engine is from. PageView.kt: writing and result with their keys.
Lists.kt: languages, history, favorites. MainActivity.kt: what happens, the worker threads, dialogs.

Never weaken: one model at a time, only on the worker thread, released when the app is hidden; no connection except in MainActivity.Getting;
a language's folder gets its name only when every file has the right checksum; no models that are for non-commercial use only.
