# Clamshell

A terminal for the TCL Flip 2, with Termux's packages. Read STATUS.md first. The rules for all apps are in ../NEW-APPS.md; docs/notes.md has how the packages
run here and what differs between shells; app/src/main/cpp/README.txt says where the native parts are from.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- An optimized copy for trying on the phone, signed with the debug key: `gradlew assembleRelease -PtestCopy` (same ID as the debug build)
- The ready-made commands: app/src/main/assets/commands.txt. The tests check every line of it
- After a change to quote(): the tests write app/build/quotes.sh; run it with bash and with the phone's sh
- ../Shared is a module that other apps also build in; from it come the dialogs and colors

Plain Kotlin with tests: Typing.kt (letters, key pages), Commands.kt (the lists, blanks, quoting, what is risky or secret), Hosts.kt, Setup.kt (download, unpack).
Linux.kt: proot, the environment, installing. Shell.kt: the one session and its service. KeyPad.kt: typing for TermView.kt (the terminal) and LineView.
Screens.kt: lists, the line editor, setup. MainActivity.kt: what happens. com/termux: Termux's emulator, kept unchanged.

Never weaken: a picked command is never run, only put on the line; what fills a blank goes through fit(); no place for passwords, and none in saved commands or
the history; the archive is checked against its sum; nothing in the background without a session.
