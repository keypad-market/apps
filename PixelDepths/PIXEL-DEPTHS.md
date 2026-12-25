# Pixel Depths

A keypad version of [Shattered Pixel Dungeon](https://github.com/00-Evan/shattered-pixel-dungeon) 4.0.4 (commit f04c9b0) for
240x320 phones without a touch screen, changed in 2026. License: GNU GPL version 3 or later, see `LICENSE.txt`.

Main changes: `ui/KeyFocus.java` (every screen works with keys), a 1.5x scale in `PixelScene`, keypad bindings in `SPDAction`,
no network, no links, upright only, new name and icon.

To build: `gradlew :android:assembleRelease`.
