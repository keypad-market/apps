# Zip Tie: status

## Where we are
The owner tried version 1 and is happy with it (2026-12-26). Version 1.0 was released in Keypad Market on 2026-12-26. Mock-ups (approved): docs/mockups.png, icon: docs/icon.png.

The owner's choices: a separate app that asks for the storage permission with Android's normal pop-up (so it is built under Android 10's rules,
targetSdk 29); Dog Ear stays without permissions and shares the list screen and dialogs (../Shared); documents open in Dog Ear.
libarchive and the compression libraries it needs are the only third-party code.

## What works
- Browsing folders and inside zip, tar, gz, tar.gz, 7z, RAR 4 and RAR 5 without unpacking; sizes, free space, properties
- Extracting all, one or selected items to a folder with the archive's name next to it; asks when files are already there (keep both, skip, replace)
- Making zips, renaming, deleting (asks, "No" is preselected), opening one file in another app, progress and cancel
- Clear messages for passwords, split, too large, too many files, damaged, unknown kinds

## Measured on the phone (2026-12-26)
- APK: 288 KB, of which about 142 KB for RAR and 7z with their notices
- Unpacking 37 MB: zip 1.7 s, tar.gz 2.4 s, 7z with Deflate 1.9 s, LZMA2 3.2 s, BZip2 12 s; PPMd about a minute
- Many small files: 0.05 to 0.1 s for each, most of it Android's index of files
- Memory (PSS) while unpacking a 7z with 64 MB PPMd: the app 42 MB, the unpacking process 51 MB
- 287 RAR, 7z and other archives through the app's own code (PhoneTest), many of them damaged on purpose: no crash

## Not tested
- RAR files made by a current WinRAR (only libarchive's own test files), an SD card (none in the phone), a really full phone,
  Android ending the unpacking process halfway (only in the unit tests), closing the phone during a long job

## Left out
- Passwords, split archives, solid RAR 4 (libarchive can't), RAR 5 with a dictionary over 64 MB, changing what is in an archive,
  archives in archives, choosing another folder to extract to, self-extracting .exe, the original dates of extracted files
