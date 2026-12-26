# Notes

## Files on this phone (tried 2026-12-25)
- OPEN_DOCUMENT with CATEGORY_OPENABLE and OPEN_DOCUMENT_TREE: no app answers. OPEN_DOCUMENT without the category opens the file manager, but it
  returns nothing: it opens the chosen file with ACTION_VIEW.
- GET_CONTENT with application/pdf: the file manager says "No files", always. With */* it works and returns a content:// address of its own
  FileProvider, seekable. takePersistableUriPermission fails, and after a force-stop the address can't be opened anymore. So: copy the file.
- The file manager opens PDFs with ACTION_VIEW, content://media/..., application/pdf.
- `adb push` leaves files "pending" in the media index; the file manager can miss them until is_pending is 0 and scan_file was called.
- InputStream.readNBytes doesn't exist on Android 11.

## Pictures on this phone (tried 2026-12-26)
- BitmapRegionDecoder crashes (null pointer in getISOSpeedRatings, SkJPEGImageDecoder of libhwui) for every JPG tried in an isolatedProcess: MediaTek's code
  wants /dev/ion, which such a process may not open. PNG and WebP work, and so does BitmapFactory with inSampleSize for JPG.

## Speed on this phone (measured 2026-12-26)
- BigDecimal works through native code on Android (je_malloc, BN_div in the profile): slow for a million numbers. Decimal in Formats.kt replaces it.
- Of the time for a large Excel sheet, about half is Android's own XML reader (Expat through JNI).
- Profiling plain Kotlin: a small main class with `CLASSPATH=app-debug.apk:bench.dex simpleperf record -g app_process …` in adb shell.
- For test scripts: `input text` goes through the T9 keyboard, so 77 becomes a letter; `input keyevent --longpress 14` types a 7.
