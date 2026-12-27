# Ghosty: status

## Version 1.2: the ghost talks
Published 2026-12-26.

- 331 things to say, in `app/src/main/assets/lines.txt`, which explains its own format. `Talk.kt` picks from it, `MainActivity` shows it
- A ghost speaks when you open the game, after a meal, a game, a change of clothes and the dungeon, and about every 25 seconds by itself
- At most one question every 15 minutes. Left / Right and OK answer it, because every number key already does something. An answer changes
  happiness by -2 to +5; no answer changes nothing, and feeding or playing ends the question
- The last 60 lines are not said again while there is anything else to say
- Meals are candles with a flavor, because the game always drew a candle. The favorite follows from the moment of birth, so the save did not
  change and old ghosts have one too. Never change the order of `Food`. It is shown in the Hall
- The bubble always keeps its place, so the ghost doesn't jump. It is drawn one step smaller for that (8 instead of 9 pixels per art pixel)

## Tested
- Saves made with the real version 1.1, for the current ghost and one in the hall, load in 1.2 unchanged
- Every line fits in two rows with the phone's own font, also with the widest name (`LinesFitTest`, needs the phone)
- APK 170 kB, was 146 kB

## Not tested on the phone
- Talking in its sleep, winning a boss fight and leaving the dungeon with loot: only in unit tests

## Release notes 1.2
Your ghost talks! It has moods, opinions, a favorite candle, and now and then a question for you.
