# Rabbit Hole: status

## Where we are
Version 1.0, first version. Published 2026-12-26. The name: one link leads to the next. Name and icon have nothing of Wikipedia's.

## Choices
- One part of an article at a time, the next one early: most people read the start, and that is a tenth of the data
- The facts box goes below the introduction: on 240 pixels it would push the text two screens down
- Small tables are drawn; bigger ones become one paragraph for each row; more than 10 columns become a note
- Simple formulas are written in letters, others as [formula]
- Read again within a day: from the cache. Later: loaded anew, and the old copy only when there is no connection
- A saved article has no pictures; the menu saves it with one question for the whole page
- Web links ask first and then go to the phone's browser

## Measured
- APK 0.17 MB. Memory 31 to 34 MB
- Opening an article on Wi-Fi: 0.4 to 0.8 s, of which the phone needs 15 to 20 ms for reading and 30 to 140 ms for laying out
- Data: opening 2 to 19 kB. Reading to the end: Haiku 49 kB, Lion 141 kB, Albert Einstein 200 kB, The Beatles 230 kB. Saving is a bit less. A search 1 kB
  for each pause in typing, a picture about 50 kB

## Tested
- Unit tests with 53 real answers of 30 articles in 11 languages, 3 of them written right to left
- By keys: search, random, links and back to the same place, contents, text size, pictures, saving and removing, history, languages, Arabic articles, restart
- With a slow, a broken and no connection (debug build through tools/bad_connection.py)

## Not tested, or weak
- Mobile data, and signing in to a Wi-Fi network
- "Facts" and the app's own words are English in every language
- Many tables in long lists turn into long texts; maps, music and sounds are left out
- Rare scripts depend on the phone's fonts

## Store text
A light reader for Wikipedia in 109 languages, with saved articles. Unofficial.
Category: Tools

## Release notes 1.0
Read Wikipedia with keys: suggestions, links, contents, four text sizes, pictures when you want them, and articles saved for offline.
