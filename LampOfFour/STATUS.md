# Lamp of Four: status

## Where we are
Version 1.0, first version. Published 2026-12-26. RULES.md has the rules.

## Choices
- The core: each round one die for every hero, all open, and the foes show what they will do. Each hero takes one die, and each class wants another one.
  So a bad roll is still a puzzle, and luck is seen before the choice, not after it
- A run only offers a list of choices and takes one. Screen, bots and save use the same list; the save is the seed and the choices, so quitting never rolls again
- Oil is the clock: every new room burns 1, so looking everywhere has a price
- Nobody dies for good. Embers are kept after a lost run, so that every run brings something
- From round 7 on every round hits harder: no fight can drag on
- In a dead end the arrow points to the nearest closed door, and # walks there. Without that the way back was the dullest part of the first run
- The same foes don't come twice while there are others: the first try had three coal imps in a row
- The first walk is a fixed small run with a porter who says one thing whenever something is new. Its embers count once

## Balance, 1,400 runs each, all 70 parties
- New party: random bot 0%, simple bot 15.4%, careful bot 47.7%. The careful one was meant to be near 40; it plans every round perfectly, which people don't
- Careful bot, one level up for each step deeper: 71%, 55%, 74%, 58%. The uneven steps come from which of the two is stronger first
- By class with the careful bot: Smith 63, Slinger 58, Locksmith 52, Surveyor 46, Doorkeeper 44, Wick 42, Mender 38, Ringer 38
- By gear: 46 to 68%, best the boat hook. By keeper: 46 to 52%
- A fight lasts 3.1 rounds on average, the longest of 1,400 runs 22, against a keeper. Events never repeat in a run
- Items were not measured one by one. The bots never use the smoke jar, and hardly the oil flask in a fight

## Measured on the phone (optimized)
- APK 0.14 MB, no permissions. Memory 22 to 26 MB. Opens in 0.5 s, 0.13 s when it is still in memory

## Tested
- Unit tests: tables, 3,000 maps, fights, saving in the middle of a run, same seed same run, the way back, the first walk
- By keys on the phone: the first walk and one whole run decided by hand (won in round 9 against the keeper), then two whole runs with the careful bot's
  choices sent as key presses and every screen looked at (both lost to the keeper, close). Between and after them wording, the way back, the full bag and
  the last frame of the tumbling dice were fixed
- Changing places, healing and refilling, fleeing and coming back, map, party, dice log, rules, licenses, help, new levels, giving up, leaving with Home,
  force-stop in the middle of a fight (the same dice are still there), an incoming call in the middle of a run. No crash

## Not tested, or weak
- How long a run takes a person: 117 choices on average, so 15 to 30 minutes is a guess from the number of choices
- Only one of the three runs was decided by hand, and nobody else has played it
- The map is narrow in places: with few doors per room, exploring is often a line. The Surveyor makes the choice of doors worth more
- An update that changes the rules ends a run that is still open. Its embers are kept

## Store text
A dice dungeon for four heroes. Pick a die for each of them, find the Great Lamp, and light it before your oil runs out.
Category: Action

## Release notes 1.0
Eight heroes, 23 foes, over 30 odd events, and a map that is drawn while you explore. Works offline and without any permission.
