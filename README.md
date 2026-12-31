# Apps for keypad phones

The source code and APK files of the apps in [Keypad Market](https://github.com/keypad-market/keypad-market), a small app
store for Android phones with a keypad and no touchscreen.

**To install them, get [Keypad Market](https://github.com/keypad-market/keypad-market#install-it) first.** It installs and
updates everything below. You can also download single APK files from the [releases](https://github.com/keypad-market/apps/releases).

They need Android 11 or later. They are made for and tested on one phone, the TCL Flip 2 (240x320).

| App | Kind | What it is |
|---|---|---|
| [Beat Hopper](BeatHopper) | Action | Jump, flip and fly to the beat in 6 musical levels, with practice mode. |
| [Freedoom](Freedoom) | Action | Classic Doom shooter with free levels: 68 to fight through. |
| [Ghosty](Ghosty) | Action | Hatch a pet ghost, feed it, play and explore dungeons. |
| [Lamp of Four](LampOfFour) | Action | A dice dungeon: lead four heroes to the Great Lamp before the oil runs out. |
| [Long Dawn](LongDawn) | Action | Found cities, explore and outlast six tribes. Turn by turn. |
| [Pixel Depths](PixelDepths) | Action | Turn-based dungeon crawl. Every run is different. |
| [Rising Tower](RisingTower) | Action | Hop up an endless tower before the lava catches you. |
| [Yeti Run](YetiRun) | Action | Ski past trees and rocks, land tricks and outrun the yeti. |
| [Chess](Chess) | Board & cards | Chess for two players or against the computer. |
| [Reversi](Reversi) | Board & cards | Reversi against the computer or a friend. |
| [Solitaire](Solitare) | Board & cards | Classic solitaire card game for keypad phones. |
| [Yacht](Yacht) | Board & cards | Classic Yacht dice, solo or for 2 to 4 players. |
| [2048](2048) | Puzzle | Slide and merge tiles to make 2048. |
| [Crate Pusher](Sokoban) | Puzzle | Push boxes onto goals. 40 original levels. |
| [Daily Word](DailyWord) | Puzzle | Guess the 5-letter word of the day in 6 tries. |
| [Minesweeper](Minesweeper) | Puzzle | Classic Minesweeper for keypad phones. |
| [Puzzle Box](PuzzleBox) | Puzzle | Ten logic puzzles: Bridges, Light Up, Towers and more. |
| [Slide Puzzle](Slide) | Puzzle | Slide the number tiles into order: 3x3, 4x4 or 5x5. |
| [Stack Kiln](StackKiln) | Puzzle | Falling clay blocks: join 4 of a glaze to fire them. |
| [Sudoku](Sudoku) | Puzzle | Sudoku with easy, medium and hard puzzles for keypad phones. |
| [Calories](Calories) | Tools | Simple daily calorie log with saved foods. |
| [Clamshell](Clamshell) | Tools | A terminal with ssh, git and Termux packages. Commands to pick by number. |
| [Countdown](Countdown) | Tools | Count the days to birthdays, bills and events. |
| [Dog Ear](DogEar) | Tools | Read PDF, Word, Excel, text and picture files. Offline. |
| [Mail Slot](MailSlot) | Tools | Read and send Gmail and Yahoo mail, with files. Needs an app password. |
| [Meditate](Meditate) | Tools | Meditation timer with a soft bell, even with the flip closed. |
| [Picker](Picker) | Tools | Flip a coin, roll dice, or pick a number or list item. |
| [Porthole](Porthole) | Tools | A private web browser for keypads: keeps no history, blocks pop-ups and many ads. Searches with Google. |
| [QR Reader](QrReader) | Tools | Scan QR codes with the camera, then open the link or copy the text. Offline. |
| [Rabbit Hole](RabbitHole) | Tools | A light Wikipedia reader in 109 languages, with saved articles. Unofficial. |
| [Shopping](Shopping) | Tools | Shopping lists with quantities, regulars and suggestions. |
| [Tally](Tally) | Tools | Count habits and goals, with streaks. |
| [Thumb Index](ThumbIndex) | Tools | Offline dictionary and thesaurus: 150,000 words with examples and synonyms. |
| [Translate](Translate) | Tools | Offline translator: English to and from 56 languages. |
| [KLM Chat](KlmChat) | Tools | Chat with a tiny AI that runs on the phone itself, without the internet. Fun, but often wrong. |
| [Tiny Poet](TinyPoet) | Tools | A tiny AI that writes poems, ballads or Homer-like prose. Offline. |
| [Unofficial TG for Keypads](UnofficialTelegram) | Tools | Chats and groups with the Telegram API. Not the official app. |
| [Zip Tie](ZipTie) | Tools | Open, extract and make archives: zip, 7z, RAR and tar. Offline. |

## Building

Each folder is its own Android project. Open it in Android Studio, or run this in it:

```
gradlew assembleDebug
```

Pixel Depths uses `gradlew :android:assembleDebug`. Clamshell, Freedoom, KLM Chat, Puzzle Box, Translate and Zip Tie also need Android's NDK.
Clamshell, Dog Ear, KLM Chat, Lamp of Four, Rabbit Hole, Thumb Index, Tiny Poet, Translate and Zip Tie share code in the [Shared](Shared) folder, so keep it next to them.
KLM Chat also needs `model.klm` from [its release](https://github.com/keypad-market/apps/releases/tag/klmchat-1.0), in `KlmChat/app/src/main/assets`.

## Licenses

| App | License |
|---|---|
| Freedoom | GNU GPL version 2. Levels, art and sound: BSD, by the Freedoom contributors. See [its README](Freedoom/README.md) |
| Pixel Depths | GNU GPL version 3 or later. A changed version of [Shattered Pixel Dungeon](https://github.com/00-Evan/shattered-pixel-dungeon). See [its notes](PixelDepths/PIXEL-DEPTHS.md) |
| Puzzle Box | Puzzles from Simon Tatham's collection, MIT. See [the license](PuzzleBox/app/src/main/assets/LICENCE.txt) |
| Mail Slot | Uses [Eclipse Angus Mail](https://github.com/eclipse-ee4j/angus-mail), Eclipse Public License 2.0 |
| Unofficial TG for Keypads | Uses [TDLib](https://github.com/tdlib/td), OpenSSL and SQLCipher. See [their licenses](UnofficialTelegram/app/src/main/assets/licenses.txt) |
| Zip Tie | Uses [libarchive](https://github.com/libarchive/libarchive), liblzma, zstd and bzip2. See [their licenses](ZipTie/app/src/main/assets/licenses.txt) |
| Translate | GNU GPL version 3 or later, with the code it uses from Shared. See [the license](Translate/LICENSE). Uses [slimt](https://github.com/DavidVentura/slimt) and other libraries, see [their licenses](Translate/app/src/main/assets/licenses.txt). It downloads language models by Mozilla, MPL 2.0 |
| Clamshell | GNU GPL version 3, with the code it uses from Shared. See [the license](Clamshell/LICENSE). Uses parts of [Termux](https://github.com/termux/termux-app), [proot](https://github.com/termux/proot) and talloc, see [where they are from](Clamshell/app/src/main/cpp/README.txt). Not an official Termux app |
| KLM Chat | The AI: [KLM 1.6 Chat](https://huggingface.co/MinimaLabs/KLM-1.6-Chat) by Minima Labs, Apache License 2.0, changed. See [the license](KlmChat/app/src/main/assets/licenses.txt). Not made or approved by Minima Labs |
| Thumb Index | The dictionary: CC BY-SA 4.0. See [its sources and licenses](ThumbIndex/app/src/main/assets/licenses.txt) |
| QR Reader | Uses [ZXing](https://github.com/zxing/zxing), Apache License 2.0. See [the notice](QrReader/app/src/main/assets/licenses.txt) |
| Porthole | The list of ad addresses is [AdAway's](https://github.com/AdAway/adaway.github.io), CC BY 3.0 |
| Daily Word | Word lists: see [the license](DailyWord/app/src/main/res/raw/licenses.txt) |
| Tiny Poet | Poems, ballads and translations from Project Gutenberg, public domain; some text by Qwen3-14B, Apache 2.0. Word lists: LDNOOBW, CC BY 4.0, and profanity-list, MIT. See [their licenses](TinyPoet/app/src/main/assets/licenses.txt) |

Everything else here that I made (code, art, sounds and text), including the [Shared](Shared) folder, is under the
[MIT License](LICENSE): use it, change it and share it for any purpose, as long as copies keep the copyright and license notice.
This also covers my own files in the apps above, but it does not change the licenses of other people's work. Freedoom,
Pixel Depths, Translate and Clamshell as a whole stay under the GPL.
Libraries from AndroidX and Kotlin are under the [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).
