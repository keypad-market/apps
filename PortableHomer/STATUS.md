# The Portable Homer: status

## Where we are (2026-12-28), read this first
The owner decided it is a **voice inside Tiny Poet**, not an app of its own; it ships with Tiny Poet 1.1 (see ../TinyPoet/STATUS.md).
The separate app was removed (it is in git history at commit f421fe1). What the notes below say about the separate app is history;
what they say about the texts and training still holds.
Idea the owner liked: more voices later, each its own model (ballads first), perhaps started from Tiny Poet's weights.

## Earlier notes
## Where we are (2026-12-28), read this first
A new app, not published, not in the store yet. The owner wants it published as a new app next to Tiny Poet (Tiny Poet stays).
Brief from the owner: writes passages that sound like the Iliad, the Odyssey, Gilgamesh, Greek tragedy and philosophy; trained on the Greek
epics, tragedies, philosophy and anything with that sound; rented GPUs and distillation allowed. Decided with the owner:
- **Prose.** All texts are reflowed into prose paragraphs, verse translations too (Quintus, Beowulf, Edda, Kalevala, Storr's Sophocles):
  one form, so a tiny model doesn't muddle two
- **Mostly real translations, plus teacher passages.** Real public domain translations give the sound. A smaller share (about 5,000
  passages) written by Qwen3-30B-A3B-Instruct-2507 (Apache 2.0, on a rented GPU, as in ../KlmTune/teacher.py; never Claude or other
  commercial AIs) on the app's themes, so a theme title leads to a passage about it
- Same model as Tiny Poet: character-level, about 2.7M numbers, so the phone writes about 25 letters a second
- Name "The Portable Homer" is fine (no brand)

## Trained (2026-12-28), runs/v1 exported to the app
- Books 11.7M letters (train/clean.py; Edda dropped) + 2,835 teacher passages (Qwen3-14B, Apache 2.0, teacher.py, merge.py), 22%.
  L40S pod, 38,720+ steps, about $0.80; pod deleted, $3.85 left. 1.54 bits a letter on held-out book passages
- Work titles (THE ILIAD, A DIALOGUE...) write in the translators' voice and copied no run of 8 words from the books in 16 samples.
  Theme titles (THE SEA, FATE...) exist only in teacher text, so they write in the teacher's florid voice ("voice a thunderclap")
  and now and then repeat its stock phrases
- App built 2026-12-28: titles (13 books, then 20 themes), strings, licences, column icon. Unit tests (parity too), lint, release build pass;
  the test copy wrote The Iliad and The Sea on the phone, 67 MB PSS. Ready to sign: release-apps-9/sign-portablehomer.cmd. Not yet tried:
  saving, own words, force-stop. Still to do when released: catalog.json entry, apps-README rows, publish-source.sh APPS

## Done
- Project copied from ../TinyPoet (tracked files only), renamed: package io.github.djmcc34.portablehomer, label "The Portable Homer",
  test build ".test" / "The Portable Homer test". Not built yet. Still Tiny Poet's: strings.xml texts (poems, poet), THEMES in
  MainActivity.kt, assets/poet.bin, licenses.txt, icon, CLAUDE.md
- train/get_texts.py: the 29 books (list, translators' death years, caps on long ones) -> docs/sources.csv; `--get` downloaded all 29
  into train/data/raw (22 MB). Uses ../TinyPoet/train/venv and TinyPoet's get_books.fetch
- Left out, with reasons in get_texts.py: King James Bible (Crown patent in the UK, licence not clear everywhere), Gilbert Murray
  (died 1957), Gilgamesh (Gutenberg has only scholarly fragments: the teacher passages carry its style)

## Next
1. train/clean.py for prose, then train.txt and heldout.txt in Tiny Poet's format: "#TITLE\n" + paragraphs separated by blank lines +
   "\n"; the app stops at '#'. Reuse TinyPoet clean.py's normalize(), REPLACE, CHARS and blocklist (import or copy). Titles: the
   "shown as" column (THE ILIAD, A TRAGEDY, A DIALOGUE...). Passages of about 1,200 to 2,000 letters at paragraph ends
   - Skip introductions: start each book at its first real line. Markers found (in the text between *** START and *** END, \r removed):
     2199, 1727, 1728, 3059: first unindented "^BOOK I\.?$" (the contents are indented). 22382 "^BOOK THE FIRST". 74231, 6370
     "^CHAPTER I$". 348 unindented "^THE THEOGONY" (check if Works and Days comes first). 830 unindented "^BOOK I$". 658 "^BOOK I:".
     73488 "^BOOK I$". 15081 "^HECUBA\.$". 27458 "^PROMETHEUS CHAINED". 31 first "^ARGUMENT". 1497 and the other dialogues
     unindented "^PERSONS OF THE DIALOGUE"; 1656 (Apology) at "How you, O Athenians". 79976 "^CATH-LODA". 1152 "^CHAPTER I\. Of Sigi".
     981 "^LO, praise". 73533 "^VOLUSPO" (heavy notes in brackets between stanzas). 5186 the second "RUNE I\.". 15474, 15475
     "^SECTION I$"
   - Drop: [Illustration], [notes] and footnote marks [12], headings (BOOK, SECTION, CHAPTER, RUNE, ARGUMENT, all-caps lines), notes
     and index at the end, paragraphs with several digits or under 40 letters. Apply the caps from get_texts.py. Read samples by eye
2. Teacher passages: prompts on themes (The Sea, Battle, The Gods, Homecoming, Wrath, Grief, A Feast, A Journey, Fate, Night,
   Gilgamesh-style ones...), about 5,000, in Butler-like prose. One rented pod can also write Tiny Poet 1.1's teacher poems (below)
3. Train on a rented GPU (much faster than the PC's Quadro M2000M; Tiny Poet's loss was still falling after 6 h). Every pod needs the
   owner's go with the price first. Runpod balance about $4.65 on 2026-12-28
4. App: THEMES = the work titles + teacher themes; strings ("passage", not "poem"); icon (show a 29 px preview); licenses.txt with every
   translator; export.py, parity test; phone test with the test copy; then the store entry, sign-portablehomer.cmd and sign-all.ps1
   entry, release only when the owner asks
