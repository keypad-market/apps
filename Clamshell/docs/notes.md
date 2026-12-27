# Notes

## Termux's packages in an app with another ID (tried 2026-12-26 on the TCL Flip 2, Android 11, 32-bit)
- Termux's packages have /data/data/com.termux/files built in, and its wiki says they don't work under another name:
  https://github.com/termux/termux-packages/wiki/Building-packages. With proot binding our folder to that path they do, unchanged, with apt.
- From targetSdk 29 on Android refuses to start a program from an app's own folder (execute_no_trans), but reading one into memory as code is
  allowed. proot starts every program through its loader, and that is in the APK (lib*.so, unpacked by useLegacyPackaging). Works with targetSdk 29 and 37.
- proot needs PROOT_LOADER (the loader's path) and PROOT_TMP_DIR. Ending proot ends everything started in it.
- proot keeps the folder a program is in to itself: /proc/PID/cwd stays where it started. So the shell writes it to a file with each prompt.
- /data/app/~~x==/ holds ~, so don't use that as a separator.
- The archive with the first packages is on https://github.com/termux/termux-packages/releases; those of 2024 are still there. After unpacking it,
  etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh has to run once.
- Cost: a program takes about 0.15 s to start. Hard links aren't allowed (nor in Termux itself).

## Shells
- mksh, Android's sh, reads \x0ab in $'...' as one long number, bash as two digits and a b. Octal (\012) means the same in both.
- bash leaves lines out of its history by HISTIGNORE; a colon separates the patterns, \: is a real one. PROMPT_COMMAND="history -a" writes each line at once.

## The official Termux with this phone's keys (0.118.3)
- Works: typing through the phone's keyboard, history with the D-pad, its menu.
- Doesn't: the row with Esc, Ctrl, Alt, Tab and | is only for touch, sessions are behind a swipe, * opens emojis. The row and TCL's empty key bar take a third of
  the screen. 105 MB of memory. Volume down as Ctrl wasn't properly tried.
