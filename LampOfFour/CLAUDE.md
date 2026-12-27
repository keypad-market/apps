# Lamp of Four

A solo dungeon game with dice for the TCL Flip 2. Read STATUS.md first. RULES.md has the rules, NEW-APPS.md in the folder above the rules for all apps.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`; an optimized test copy: `gradlew assembleRelease -PtestCopy`
- Tables are text files in app/src/main/assets: classes, foes, items, rooms, events. Each says how it is written. rules.txt is what the game shows
- Balance: `LAMP_RUNS=1400 LAMP_DEPTHS=1,2,3,4 gradlew testDebugUnitTest`, then read app/build/balance.txt. Without LAMP_RUNS only 400 runs, which catch
  what is broken. After every change in a table or rule: simple bot about 15%, careful bot 40 to 50%, random never
- A whole run on the phone, screen by screen: KeysTest writes the careful bot's choices as key presses (LAMP_KEYS)
- ../Shared (RowsView, Dialogs) is built in by other apps too

Plain Kotlin with tests: Tables.kt (text files, dice), Dungeon.kt (map), Fight.kt, Game.kt (a run), Save.kt (levels, saved run).
A run only offers `options` and takes a number with `choose`. The screen, the bots and the save all use just that: the save is the seed and the numbers chosen.

Never weaken: the same seed and choices give the same run; every choice is saved. When a change in the code makes old runs go another way, raise RULES in
Save.kt, or saved runs go wrong. Changes in the tables are noticed by themselves.

File map: GameView.kt
- Keys: what each key does, walking, targets
- What can be done in a fight: the lines below the dice
- Drawing: the screen, texts and choices, foes, heroes, dice
- The map: rooms, doors, signs
