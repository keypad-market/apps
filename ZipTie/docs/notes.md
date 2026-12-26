# Notes (tried 2026-12-26)

## File access on the phone, app without permissions (target 37)
- Sees folders, but no files of others: not listed, and opening, overwriting, renaming or deleting them fails (EACCES)
- Can make folders and files in Download and Documents and rename and delete its own; can't make a folder in the top of the storage
- With WRITE_EXTERNAL_STORAGE, targetSdk 29 and requestLegacyExternalStorage, everything works on all shared files: list, read, overwrite, rename,
  delete, folders in the top of the storage. The pop-up is Android's normal one; asking for WRITE also gives READ. With targetSdk 30 or more this
  would need "All files access" instead
- After refusing twice Android doesn't ask again: Settings, Privacy, Permission manager
- One small file costs 30 to 55 ms to create, 35 to rename, 50 to delete
- No folder picker (OPEN_DOCUMENT_TREE has no app). No SD card in the phone. The settings screens for "all files access" exist, not opened yet
- No app answers VIEW for zip, rar, 7z, tar or gz

## libarchive 3.8.12, armeabi-v7a, only the 7z, RAR and RAR5 readers
- With xz (liblzma) 5.8.5, zstd 1.6.0, bzip2 1.0.8, all static, and Android's own zlib: 217 KB, 134 KB compressed. SHA-256 of all four checked
- Flags: -Os -ffunction-sections -fdata-sections -fvisibility=hidden, link with --gc-sections --exclude-libs,ALL -s
- xz: XZ_ENCODERS= needs XZ_MICROLZMA_ENCODER=OFF. libarchive: a liblzma without encoders needs LIBLZMA_HAS_EASY_ENCODER=1 set by hand
- Its 223 test archives (libarchive/test/*.uu): no crash on the phone. Unpacking 37 MB: Deflate 0.7 s, LZMA2 2.1 s, BZip2 11 s, PPMd 63 s;
  most memory 66 MB (PPMd with 64 MB)
- RAR5 with a dictionary over 64 MB is refused by libarchive; 7z allows up to 1 GB, so set a lower limit of our own (about 280 MB was free)
- An encrypted RAR4 gives a misleading error ("Invalid PPMd sequence"): check the encrypted flag before reading
- Don't read data of folder entries in RAR5: that is an error
- rar_ppmd_lzss_conversion.rar unpacks to 242 MB: good for testing the size limit
- A 7z is listed at once, also a solid one. A solid RAR5 is unpacked once to list it. Solid RAR4: "RAR solid archive support unavailable"
- RLIMIT_DATA in the unpacking process (150 MB more than it has) turns a dictionary that is too large into a normal error

## Testing on the phone
- Put archives in Download/ziptie-test, give "Zip Tie test" the permission, install the debug build and its test APK (assembleDebugAndroidTest), then
  `adb shell am instrument -w io.github.djmcc34.ziptie.test.test/io.github.djmcc34.ziptie.PhoneTest`; results.txt appears in that folder
- About 1 s for each RAR or 7z, most of it starting the process
