# Freedoom for keypad phones

The game engine is [doomgeneric](https://github.com/ozkl/doomgeneric), under the GNU GPL version 2 (`app/src/main/assets/GPL-2.0.txt`).
It is in `app/src/main/cpp/doom`, changed in 2026: `i_sound.c`, `m_menu.c` (saving without typing, last slot kept for the automatic save), `i_system.c` (error log), `g_game.c` (a failed save keeps the old one) and
higher drawing limits in `p_spec.*`, `r_defs.h`, `r_plane.c` and `r_things.h`. The rest of `app` is new, under the same license.

To build: put `freedoom1.wad` and `freedoom2.wad` from [Freedoom 0.13.0](https://github.com/freedoom/freedoom/releases) in
`app/src/main/assets`, then run `gradlew assembleRelease` with Android's NDK installed.
