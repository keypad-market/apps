# KLM Chat

A chat with KLM 1.6, a language model of 99 million parameters, on the TCL Flip 2 itself and without the internet. Read STATUS.md first. The rules
for all apps are in ../NEW-APPS.md.

- app/src/main/assets/model.klm (113 MB) isn't in git. If it is missing: in ../KlmTest run `../TinyPoet/train/venv/Scripts/python.exe export.py
  build/q8.klm` and copy it here. ../KlmTest/STATUS.md has the model, its measurements and how it was checked against Python
- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- An optimized copy for trying on the phone, signed with the debug key: `gradlew assembleRelease -PtestCopy` (same ID as the debug build)
- After a change in klm.cpp: ../KlmTest/build.bat, then check.py and undotest there

cpp/klm.cpp: the model, the tokenizer and the conversation, also the command line program of ../KlmTest. cpp/jni.cpp and Engine.kt: the way to it.
Words.kt: half letters and Markdown, plain Kotlin with tests. ChatView.kt: the screen and its keys. MainActivity.kt: the worker, menu, draft.

- Only the worker thread calls Engine. Engine.rest() after every answer: waiting threads would keep the processor busy
- Nothing runs while the app is hidden. No internet permission
- `setDecorFitsSystemWindows(false)` and adjustResize: without both, Android doesn't say how high the T9 keyboard is
- The T9 keyboard gives the OK that sends a message twice (Enter, then Center 30 ms later): ChatView.since
