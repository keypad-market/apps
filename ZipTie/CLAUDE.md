# Zip Tie

An archive manager for the TCL Flip 2: zip, tar, gz, tar.gz, RAR and 7z. Read STATUS.md first. The rules for all apps are in ../NEW-APPS.md; docs/notes.md has what was found out about files, libarchive and the phone tests.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- An optimized copy for trying on the phone, signed with the debug key: `gradlew assembleRelease -PtestCopy` (same ID as the debug build)
- Every archive through the app's own code on the phone: PhoneTest.kt in src/androidTest, see docs/notes.md
- ../Shared is a module that Dog Ear also builds in: RowsView.kt (the list screen) and Dialogs.kt. After a change there, build and test both
- Plain Kotlin with tests: Archive.kt (which kind, listing, limits), Zip.kt, Tar.kt (and gz), Wire.kt (RAR and 7z from the pipe),
  Paths.kt (safe names, folders in an archive), Work.kt (extract, compress, delete)
- UnpackService.kt and cpp/unpack.c: RAR and 7z with libarchive in a process without rights; cpp/README.txt says where the libraries are from
- BrowserView.kt is the list with its keys and menu, MainActivity.kt the permission, the work with its dialog, and the messages,
  OpenProvider.kt gives one file to another app

Never weaken: `safePath` and `place` for every name, links are never made, files get their name only when complete, only files the
user was asked about are replaced, 500 MB stay free, at most 10,000 files, apps (.apk) are never opened.
