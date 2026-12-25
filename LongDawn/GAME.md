# Long Dawn: how it works

State of version 1.4, 2026-12-25.
If this file and the code disagree, the code is right.

Long Dawn is a small Civ-like game, written from scratch. You found cities, explore, research, and fight or make
peace with six tribes. You win by holding most of the cities or by learning everything, and can play on after that.
You lose when you have no cities and no units, or when one tribe rules the world.

## The phone

Everything is shaped by the one phone it runs on:

- TCL Flip 2, Android 11 (API 30), 1 GB of memory
- **240 x 320 pixels, portrait, no touchscreen.** Only a number pad, arrows, OK, two soft keys and Back
- Dialogs are plain Android `AlertDialog`s in the dark Material theme

So the art must be readable at **24 x 24 pixels per tile** and 11 x 11 for a unit inside a city.

## The code

| File | What is in it |
|---|---|
| `app/src/main/java/io/github/djmcc34/longdawn/Game.kt` | All rules, saving and loading. No Android. |
| `.../MainView.kt` | Screens, keys, dialogs, storing the save |
| `.../Art.kt` | **All pixel art** and colors |
| `.../MainActivity.kt` | Shows the view full screen, hides TCL's soft-key bar |
| `app/src/main/res/values/strings.xml` | Every text on screen, including the help |
| `app/src/main/res/drawable/ic_launcher_*.xml` | App icon: a house in front of the rising sun, in big pixels (shown at about 29 px) |
| `app/src/test/.../GameTest.kt` | 42 tests of the rules |
| `app/src/test/.../ArtTest.kt` | Checks that everything has a sprite that fits. **Nothing tests how it looks.** |

Kotlin, a plain `View` with `Canvas`, and no libraries besides JUnit. The house style is small and direct: no layers or
options that nothing uses, and comments only for what the code can't say.

## How it is drawn

The style is pixel art: little people in their tribe's color, on 24 x 24 tiles. There are **no image files**. Sprites are
text grids in `Art.kt` where every letter is a pixel, and `palette` says which color a letter is. `t`, `h` and `D` are the
owner's color, so one drawing serves every tribe. `Art` turns each picture into a small bitmap the first time it is needed.

On the phone one art pixel is one screen pixel, so the map starts and ends on whole pixels. `onDraw` redraws the whole
screen after each key. For 0.3 seconds after an order or the end of a turn, units slide to where they went and a flash marks
each fight (`Game.steps` and `Game.fights`, shown by `shown` and `drawMap`). The rules never wait for that, and any key ends it.

To change a unit, edit its grid. To add one, give it an entry in both `UNITS` and `BADGES`. Buildings are in
`BUILDINGS`, for the lists.

### Screen layout

`bar` is 8% of the height. In pixels on the phone:

| Part | Vertical position | Content |
|---|---|---|
| Header | 0 to 25 | Turn on the left, people on the right, city name in the middle on the city screen |
| Map | 25 to 265 | 10 x 10 tiles of 24 px. It scrolls when the box comes within 3 tiles of the edge |
| Info line | around 282 | What is under the box (white, left) and what OK does (yellow, right) |
| Soft keys | around 307 | Menu on the left; the next thing to do on the right |

News covers the bottom of the map in a black band, up to 4 lines, until the next key.

### Screens

| Screen | Function | Notes |
|---|---|---|
| Map | `drawMap` | The main screen |
| City | `drawCity`, then `drawChoices` | Food, work and a list of things to build with pictures, 4 rows at a time with a scroll bar |
| Learning | `drawLearning`, then `drawChoices` | Same list, for technologies. The picture is what it unlocks |
| Whole world | `drawOverview` | 5 px per tile |
| Menu, help, goals, winning, peace, yes/no | `showMenu`, `tell`, `showPeace`, `confirm` | Android dialogs |

### Order on the map

1. Terrain, coasts and finds, tile by tile (`Art.terrain`, `drawCoast`)
2. Routes of walking units, and of the selected unit to the box (`drawDot`)
3. Cities (`drawCityIcon`)
4. Units outside cities (`drawPiece`). Only the top one of a stack: the selected one, or else a ship over its passengers
5. Stack counts (`drawCount`), outside cities only
6. The yellow box around the current tile, then units in cities (`drawBadge`): a small sign of what they carry, over the top
   right of the city, so the city's number stays readable. A count under it if there are more
7. News, then the info line and soft keys

### Colors

All are at the top of `Art.kt`, except two for the map of the world in `MainView.kt`.

| Use | Color |
|---|---|
| Background, outlines | `#1B1420` |
| Unexplored | `#241D33` |
| Grass | `#77B84C` |
| Forest, trees | `#5C9E45`, `#2F7B3F` |
| Hill, on the map of the world too | `#B98E58` |
| Water, waves | `#3E86D6`, `#7DB9F2` |
| Yellow highlight | `#FFD541` |
| Beach | `#EBD08E` |
| Finds, on the map of the world only | `#7A2FA0` |

Owners (`OWNERS`), used for city roofs and the clothes of tribes:

| Number | Owner | Color |
|---|---|---|
| 0 | You (city roofs only) | `#B3341E` red |
| 1 | Reeds | `#8E5BD6` purple |
| 2 | Stones | `#E07B1A` orange |
| 3 | Wolves | `#4A4A55` dark gray |
| 4 | Herons | `#1FA6A0` teal |
| 5 | Bears | `#7A4A21` brown |
| 6 | Ravens | `#D6448F` pink |

**Your units have no color of their own.** They wear white while they need an order and gray when they don't.
That difference tells the player who still has to move, so keep it visible in some form.

### What each thing looks like now

| Thing | Drawing |
|---|---|
| Grass | Tufts and a few flowers, in 4 versions |
| Forest | Four fir trees |
| Hill | A brown hill |
| Water | Small waves, and a beach where it meets known land |
| Unexplored | Dark, with faint specks |
| Find | A chest |
| City | Three houses with roofs in the owner's color, number of people |
| Walls | A stone wall around the city |
| Settler | Covered wagon |
| Scout | Staff and pack |
| Warrior | Axe and round shield |
| Spearman | Spear and round shield |
| Archer | Bow |
| Horseman | Rider on a brown horse |
| Swordsman | Sword, tall shield and a yellow crest |
| Catapult | An arm with a stone, on wheels |
| Boat | Hull and pointed sail |
| Warship | Square striped sail, shields along the hull |
| On guard | A yellow shield in front of the unit, outside cities only |
| At war with you | Red ground under the tribe's units and cities |

A hurt unit or city shows three blocks at the bottom, yellow for each point of health left. For a unit in a city they are
to the left of its sign. Full health shows nothing.

### What the player can't see yet

These exist in the rules but have no picture, so they are openings for the art:

- Which buildings a city has, other than Walls
- That a unit in a city is on guard
- What is on board a boat, other than the count

There is no fog: once a tile is explored, everything on it stays visible.

## Playing

### Keys

| Key | Does |
|---|---|
| Arrows or 2 4 6 8 | Move the box, or aim the selected unit |
| OK or 5 | What the yellow text says |
| Right soft key | The next thing that needs you: skip a unit, open a city, learn, end the turn |
| Left soft key | Menu: Learn, Peace, Dismiss a unit, Goals, Help, New game |
| 1 | The whole world. Arrows jump 4 tiles, OK shows the place |
| \* | Your next city |
| # | One unit, then everyone on the tile, then all of its kind |
| 0 | Stay on guard, or wake the guards. Again: the next kind, and those before go back on guard |
| Back | Let go of a unit or close a screen. With nothing to let go of, it leaves the game |

Units of the same kind on a tile are selected, moved and skipped together. Those on guard or out of moves stay behind;
the info line then says "2 of 3, 1 resting". With # everyone on the tile goes; in a fight the strongest attack first. A unit sent far away keeps walking on later
turns; OK on it stops it.

### The world

- 48 x 48 tiles: a main land in the middle, sea all around, islands and lakes
- Units walk in four directions. Distances between cities count diagonals as one step
- 50 finds: 10 food, 10 work, a new person, a warrior, or a map of the area. Islands get more than their share

| Land | Food | Work | Improved by |
|---|---|---|---|
| Grass | 2 | 1 | Farming: food +1 |
| Forest | 1 | 2 | Forestry: work +1 |
| Hill | 0 | 3 | Mining: work +1 |
| Water | 2 | 0 | Fishing: food +1 |

### Cities

- A settler founds one, at least 3 tiles from any other city
- Each person works one of the 8 tiles around the city, the best first. The most is 9 people, or 12 with an Aqueduct
- Food per turn: 2, plus the worked tiles, minus 1 per person. A city grows at 8 + 8 per person
- Work per turn: 2, plus the worked tiles. It pays for what the city builds

| Building | Work | Effect | Needs |
|---|---|---|---|
| Granary | 35 | Food +2 | |
| Workshop | 35 | Work +2 | |
| Library | 40 | Research +3 | Writing |
| Walls | 40 | City defense +2 | Masonry |
| Market | 50 | 4 more units for free | Trade |
| Harbor | 50 | Food +3 | Sailing, city next to water |
| School | 70 | Research +5 | Education |
| Forge | 70 | Work +4 | Machinery |
| Aqueduct | 60 | Room for 12 people | Engineering |
| Gather food | none | Turns half the work into food | |

### Units

| Unit | Work | Moves | Attack | Defense | Needs |
|---|---|---|---|---|---|
| Settler | 40 and 1 person | 1 | | | 2 people in the city |
| Scout | 12 | 2 | | | |
| Warrior | 20 | 1 | 2 | 2 | (Bronze makes both 3) |
| Spearman | 30 | 1 | 2 | 4 | Bronze |
| Archer | 30 | 1 | 4 | 1 | Archery |
| Horseman | 40 | 2 | 3 | 2 | Riding |
| Swordsman | 50 | 1 | 5 | 4 | Iron |
| Catapult | 60 | 1 | 1, or 8 on cities | 1 | Mathematics |
| Boat | 30 | 3 | | 1 | Sailing, city next to water |
| Warship | 50 | 3 | 4 | 3 | Navigation, city next to water |

A city can also decide for itself ("City decides", `Game.decide`): a guard first, then buildings, then up to 3 guards while
they are free, and food after that. Never settlers. Its new units are on guard, so they don't ask for orders.

### Feeding the army

- 6 units are free, plus 4 for each city and 4 for each Market. Settlers don't count
- Every unit beyond that eats 2 food a turn, from the city with the most to spare
- For each city that runs out of food because of that, the cheapest unit leaves. Loaded boats stay
- Tribes don't have this rule: the number of their units is limited anyway

### Winning

- **Cities**: at least 12, and two of every three in the world
- **Knowledge**: all 18 technologies
- Checked at the end of a turn and told once. In simulated games it took 190 to 350 turns

### The tribe that wants to rule the world

- At turn 50 the tribe with the most cities sets out to rule the world. If it is wiped out, the next one follows
- It has more units than the others, better ones 30 turns earlier, and up to 8 cities of its own founding
- It is always out to get the nearest other tribe, and marches as far as it takes. It also marches on you while at war with you
- It wins with at least 12 cities and a share of the world that depends on the level. You can play on after that
- News tells about every city it gains, from the fifth on. Goals shows how far it is

### Levels

Chosen for a new game (`Level`). Older worlds are Normal.

| Level | Tribes develop | Spare units per tribe | A neighbor breaks the peace | Cities to rule the world |
|---|---|---|---|---|
| Easy | at 3/4 speed | up to 4 | 1 in 120 turns | half |
| Normal | | up to 5 | 1 in 60 | two fifths |
| Hard | at 1.5 times the speed | up to 7 | 1 in 30 | a third |

"Speed" is about every turn number in the rules for tribes: 50 becomes 67 on Easy and 34 on Hard.

A bot played 18 games, 3 of each kind. If it only defended, it always won on Easy, lost 2 of 3 on Normal and all on Hard.
If it also attacked, it always won.

### Research

Each person gives 1 point a turn, each Library 3 and each School 5. The next technology costs 40 + 20n + 10n², where n is how many you
know. Farming, Mining, Bronze, Archery, Forestry, Fishing and Writing are open from the start. After that:

- Riding needs Farming
- Masonry needs Mining
- Iron needs Bronze and Mining
- Medicine (units heal twice as fast) needs Writing
- Mathematics needs Writing and Masonry
- Sailing needs Fishing
- Navigation needs Sailing and Bronze
- Trade needs Riding and Writing
- Engineering needs Mathematics
- Education needs Medicine and Mathematics
- Machinery needs Engineering and Iron

### Fighting

- Units and cities have 3 health. Each attack is one roll, and the loser loses 1
- The attacker wins with a chance of attack / (attack + defense)
- The best defender on the tile fights. In a city it gets +1, and +2 more behind Walls. An empty city defends with 2
- When nobody is left, the attacker moves in. A captured city loses 1 person
- Units that didn't move or get attacked heal 1 a turn

### Boats

- A boat carries 4 units. It loads from the shore next to it, never inside a city
- Passengers sleep. OK on the boat ("OK: unload") wakes them to go ashore or attack
- Warships attack units and cities on the shore but can't take a city. Only warships can attack a ship at sea
- At sea ships fight, not their passengers. Whoever has no boat left goes down with it
- From turn 60, a tribe at war builds a boat if it can reach an enemy city by sea. Two or more units board it next to their
  city, land next to the enemy and attack. From turn 100 it also builds a warship. At most one of each per tribe

### Tribes

- Each starts with one city and can found new ones, up to 4, as time passes
- Their units get better at turn 40 and again at turn 80. They don't research
- Wolves and Bears are at war with you from the start, the others when you attack or when they declare war
- A tribe at war has an anger that runs down each turn, faster when it loses. At zero it wants peace: Menu, then Peace
- Peace holds for 30 turns. After that, a tribe with a city within 10 tiles of yours may declare war, one at a time
- From turn 30, neighboring tribes fight each other for a while and take each other's cities

## Building and testing

In Git Bash, from the `LongDawn` folder:

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew testDebugUnitTest assembleDebug --console=plain
A=~/AppData/Local/Android/Sdk/platform-tools/adb.exe
$A install -r app/build/outputs/apk/debug/app-debug.apk
$A shell am start -W -n io.github.djmcc34.longdawn.test/io.github.djmcc34.longdawn.MainActivity
$A exec-out screencap -p > screen.png
```

Raise `versionCode` and `versionName` in `app/build.gradle.kts` for each version. Finished versions are committed to the
`long-dawn` branch.

The debug build is its own app, "Long Dawn test" (`io.github.djmcc34.longdawn.test`), next to the real game from the store.
**Test only in that one.** The real game can't be backed up over USB, and uninstalling it erases it. To load a save:

```bash
P=io.github.djmcc34.longdawn.test
$A push save.xml /data/local/tmp/t.xml
$A shell "am force-stop $P; run-as $P mkdir -p shared_prefs; run-as $P cp /data/local/tmp/t.xml shared_prefs/longdawn.xml"
```

### Release

```bash
./gradlew testDebugUnitTest assembleRelease --console=plain
```

Then run `release-apps-9/sign-longdawn.cmd`, which asks for the key and its password, and follow "Publishing an update" in
`TestStore/PUBLISHING.md`.

Things that went wrong before:

- **Check that the game is in front before every key** (`dumpsys window | grep mCurrentFocus`). Back with nothing selected
  leaves the game, and the next keys went to the dialer and on to the carrier
- Use full names for number keys: `input keyevent KEYCODE_1`. A bare `1` is the left soft key
- In Git Bash, put `MSYS_NO_PATHCONV=1` before `adb push`, or it changes the path on the phone
- Don't name a constant after something in Android's `View`. One called `VISIBLE` was silently replaced and crashed the game

### Seeing all the art at once

It takes long to reach every unit by playing. It is quicker to edit a copy of the save, push it, and start the game.
The save is one string named `world`, with 14 parts split by `;`. Cells are numbered row by row: row * 48 + column.

| Part | Content |
|---|---|
| 0, 1 | Save version (8), turn |
| 2 | Terrain, one digit per cell: 0 grass, 1 forest, 2 hill, 3 water |
| 3 | Explored, one digit per cell. All `1` shows everything |
| 4 | At war with you, one digit per owner |
| 5 | Known technologies, by number in `Tech` |
| 6 | Cities: id, owner, cell, people, food, work, building (-1 for none), finished buildings (the sum of 1 shl number in `Build`), health, hit, decides for itself |
| 7 | Units: kind, owner, cell, moves, target (-1 for none), waiting (2 is on guard), health, hit |
| 8 | Finds: cell, kind |
| 9 | Technology being learned (-1 for none), points |
| 10, 11 | Anger and rival, one number per owner |
| 12 | Who has won: -1 for nobody, 0 for the player, or a tribe |
| 13 | The tribe that wants to rule the world (0 for none), level |

Cities, units and finds are separated by spaces, their fields by commas. Kinds, technologies and buildings are numbered in
the order of their enums in `Game.kt`, so **add new ones only at the end**, or old saves break. The save on the phone may
still be version 3, a 24 x 24 world. It grows when the game loads it, and is stored in the new form after the next change.

## Known gaps

- The numbers were tuned with simulated games, not long play by hand
- Tribes don't settle islands: their boats only carry armies
- Drawing takes about 40 ms after a key in the debug build. Heavier art should be measured on the phone:
  `adb shell dumpsys gfxinfo io.github.djmcc34.longdawn.test`
