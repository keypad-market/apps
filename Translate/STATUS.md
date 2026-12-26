# Translate: status

## Where we are
Version 1.0, first version, was released in Keypad Market on 2026-12-26. The owner approved the mock-ups (docs/mockups.png) and the keys. Icon: docs/icon.png.
License: GPL 3 or later (LICENSE), because the engine, slimt, is GPL. Name: "Translate"; "Rosetta Phone" was dropped because of Rosetta Stone.

## What works
- Writing with the phone's T9, OK translates, * swaps, results in large letters that scroll, history (last 100), favorites, copy
- Choosing languages with their size, downloading from Mozilla with checksums, cancel and going on later, deleting
- Without any connection after the download. The text being written survives closing the app

## Measured on the phone (optimized, 2026-12-26)
- APK 0.53 MB. A language is 30 to 75 MB to download and takes 20 to 36 s on Wi-Fi; French, German, Portuguese, Spanish take 74 MB each
- Start 0.6 to 1.1 s. The model loads in 2 to 2.5 s while you write (6 s for Chinese). A sentence then takes 0.1 to 0.4 s
- Memory (PSS): 170 to 195 MB with a model, 42 to 52 MB when hidden

## Not tested
- 46 of the 56 languages. Tried in the app: Spanish, French, German and Portuguese both ways, Slovak from English. Only the engine, one way:
  Japanese, Norwegian, Arabic, both kinds of Chinese
- Right-to-left text in the app itself, typing in other alphabets, a full phone, battery, mobile data

## Known
- Spanish turns "Hello." with a full stop into "Hola. Hola."; "Hello" is fine. That is the model
- Words with two meanings can go wrong: "allergic to nuts" becomes walnuts in Spanish (nueces) and French (noix)
- If Mozilla removes a file, that language can't be downloaded until make_languages.py is run and a new version is out

## Left out
- Camera, documents, voice, dictionary, detecting the language, pairs without English
- Swahili (made from NLLB, non-commercial), Georgian (not from Mozilla), Azerbaijani (not released both ways), Nynorsk (one way only)
