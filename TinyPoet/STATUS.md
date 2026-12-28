# Tiny Poet: status

## Where we are
Version 1.0 was released in Keypad Market on 2026-12-27 (release tinypoet-1.0). Training files are kept on purpose.
Was ready to sign: version 1.0 with the final model (runs/long, 6 h). Unit tests, lint and the release build pass; the release build signed
with the debug key was used by keys on the phone and is still on it (io.github.djmcc34.tinypoet.test). Sign with release-apps-9/sign-tinypoet.cmd.

## Next: version 1.1 (asked for on 2026-12-28, at the same time as ../PortableHomer)
Plan: (1) more poets, from "Idea for 1.1" under Left out (pre-1800: Shakespeare's sonnets, Donne, Herrick, ballads; Tagore's own
Gitanjali, Pauline Johnson, Claude McKay), with style themes such as Sonnet; fix the wildcard old-senses bug noted under Known;
(2) a small share (about 10%) of short themed poems in an old style written by Qwen3-30B-A3B-Instruct-2507 (Apache 2.0) on the
same rented pod as The Portable Homer's teacher passages, so themes are kept better; (3) train much longer on a rented GPU (the loss
was still falling after 6 h on the PC). Same size, so the same phone speed.
**Trained 2026-12-28:** train/runs/v11 (17,056 book poems + 1,791 teacher poems). On the 1.0 held-out poems 1.792 bits a letter against
1.815 for 1.0; 0 of 20 sample poems copied 8 words. Exported and built as 1.1 (versionCode 2), one poem written on the phone by the test copy.
Ready to sign: release-apps-9/sign-tinypoet.cmd. 1.0 data kept as data/*-1.0.txt.

**Released 2026-12-28:** 1.1 is in Keypad Market (release tinypoet-1.1) and on the owner's phone.

**1.2 (2026-12-28), released** (tinypoet-1.2, on the owner's phone; menu name of the second voice is now "Homer"): third voice, Ballads (assets/ballads.bin, trained in ../Ballads). 701 ballads from
9 books (2.3M letters) plus 868 Qwen3-14B ballads (31%), continued from v11 on a rented L40S (about $0.48; Runpod balance $3.37).
Best val 1.914 bits/letter on 29 held-out old ballads. 0 of 24 samples copied 8 words from the books (4 from the teacher). Test copy wrote
Sir Patrick Spens on the phone, 25 letters a second; APK 8.4 MB. Themes sound like the teacher, book titles like the old ballads.
Sign with release-apps-9/sign-tinypoet.cmd; store description should mention the three voices.

**Voices (2026-12-28):** 1.1 has a Voice menu item: Poet (assets/poet.bin) and The Portable Homer (assets/homer.bin, trained in
../PortableHomer). MainActivity.VOICES lists them; a new voice is a model, its titles, a parity file and a line there. Test copy on the
phone: both voices write, each keeps its title; Poet 24 letters a second, Homer 16 on a 738-letter passage (cause not looked into),
51 MB PSS. APK 5.7 MB. Ready to sign: release-apps-9/sign-tinypoet.cmd. The store description should mention Homer when released.

## What it is
A character-level transformer of 2.72 million numbers (6 layers, width 192, 6 heads, 256 letters of context), trained from scratch on
this PC from 16,650 public-domain poems (30 million letters, 342 Gutenberg books, poets who died by 1955: docs/sources.csv). It runs
in plain Kotlin on the phone. Pick a theme or your own first words and how wild; OK writes, letter by letter.

## Compared with a Markov chain (same text, 504 held-out poems)
| Model | Bits per letter on held-out poems (lower is better) |
|---|---|
| Markov, best order (6) | 2.085 |
| Tiny Poet, 3.5 h | 1.856 (on the held-out poems before contents pages were taken out: nearly the same set) |
| Tiny Poet, 6 h, in the app | 1.821 |

The Markov chain does not do better. Its poems use mostly real words but run lines on to any length and lose grammar after a few words
(train/runs/markov-samples.txt, kept out of git). The transformer keeps the shape of verse: stanzas, line lengths, rhyme now and then.
Neither copies: 0 of 50 Markov and 0 of 230 transformer poems have a run of 8 words from the training text (runs found in 3 or more
training poems count as common phrases and are allowed).

## Reading the poems
230 poems read: 140 from the 3.5 h model at temperatures 0.6, 0.75, 0.8 and 1.0, then 90 from the 6 h model at 0.6, 0.75 and 0.9.
The 6 h model writes a little better (fewer made-up words, no lists of titles); lines still run on now and then. At 0.75 about 45 of 50 have real words, good line breaks and some sense, phrase by
phrase; whole poems wander. 1.0 makes up too many words ("feckles", "luddieman"), 0.6 repeats itself. docs/samples.md has 10 typical ones.

## Decided, with the reason
- 2.72M numbers: the brief allows 1 to 3M; the phone writes about 25 letters a second at this size, so a bigger model wasn't an option anyway
- Characters, not words: 63 symbols cover all of English verse, and made-up words are rare at this size
- fp32 training at batch 64: the Quadro M2000M (Maxwell) gets nothing from fp16
- 3.5 h first and then a separate 6 h run, 9.5 h of training together (the 10 h budget): the loss was still falling at the end of the
  first. The 6 h run won, 1.821 against 1.856
- int8 weights with a scale per row in the APK (2.8 MB): a quarter of the size; the parity test uses the same rounded weights
- Temperatures 0.6, 0.75 and 0.9 for Calm, Middle and Wild, with top-20: 1.0 broke too many words
- Contents pages and dedications taken out (stanzas mostly in capitals): one poem in 50 turned into a list of titles before
- Offensive words: LDNOOBW (CC BY 4.0) and dsojevic/profanity-list (MIT), 883 entries: 16 phrases harmless in a poem ("girl on", "big black", "taste my") taken out. Poems with one are left out of training. 22
  words with old harmless senses (cock as a bird, sex, butt...) may stay in training only; the app never writes any of the 899: a blocked
  word is taken back and written again with a different letter
- The app re-reads only the last 64 letters when the 256 fill up: keeps the speed above 10 a second on long poems
- Store entries are only written below, not added to publish-source.sh: that script would put the source online before signing
- Two Lampman books (12413, 12664) are missing: 404 on every Gutenberg mirror

## Measured on the phone (TCL Flip 2, release build signed with the debug key, 2026-12-27)
- Final model: 23 letters a second on a long poem (836 letters in 35.3 s), 32 on a short one; the 3.5 h model gave 25. 12 to 13 before the
  work was spread over 4 cores
- Memory (PSS): 42 to 45 MB idle or starting, 59 to 60 MB while writing (Java heap 21 MB)
- APK: 2.88 MB (release, 2,879,002 bytes)

## Tried on the phone by keys
With the final model on 2026-12-27: Surprise me, The Sea at Wild, * saves, both soft keys open the menu, Licenses and Help scroll, Saved,
Back from a poem to the list and to the poem, OK stops, force-stop and reopen (poem kept). No crash.
With the 3.5 h model on 2026-12-27: Surprise me (title "The Columbine of England Goblet"), Night at Wild, own first words, * saves,
Saved list, Back from a poem to the list and again to the poem, # delete with Yes, the empty list, How wild, Home while writing and back,
force-stop and reopen (poem kept). With a test model on 2026-12-26: Help and Licenses scroll, # delete with No, OK stops. No crash.
Found and fixed: own words "The old grey cat" became "The old grey cataract", because the model carried on the last word; a space now
ends it ("The old grey cat of sleep").

## Not tested
- Battery, a full phone

## Known
- Surprise me titles are often made-up words ("Drilliads", "Commonnivent"): a title is one short line with little to go on
- The Theme and How wild lists open on the first item, not the current one: Shared's choose() has no such option, and other apps use it.
  The menu shows the current choice
- About 50 innocent poems were left out of training by mistake: "dick" (the name) and "jesus christ" are spelled with wildcards in the
  list ("di*ck"), so the old-senses exception missed them. Safe side; clean.py is fixed for the next training, not worth a new run

## Left out
- Rhyme or metre on purpose, titles chosen by the model for your own words, sharing
- Idea for 1.1, with a new training budget: add poems from before 1800 (Shakespeare's sonnets, Donne, Herrick, ballads) and
  English-language poets from elsewhere (Tagore's own Gitanjali, Pauline Johnson, Claude McKay), with style themes such as Sonnet. Not
  epics (they would swamp the short poems) and few translations (translators must have died long enough ago)

## Store entries (to add when publishing)
- catalog.json: description "Writes poems with a tiny AI trained on old public domain verse. Offline. Often strange.", category Tools
- apps-README.md row: `| [Tiny Poet](TinyPoet) | Tools | Writes poems with a tiny AI trained on old public domain verse. Offline. |`
- apps-README.md licenses row: `| Tiny Poet | Poems from Project Gutenberg, public domain. Word lists: LDNOOBW, CC BY 4.0, and profanity-list, MIT. See [their licenses](TinyPoet/app/src/main/assets/licenses.txt) |`
- publish-source.sh: add TinyPoet to APPS (train/ goes too; its venv, data and runs are not in git)
- Release notes 1.0: "First version. Pick a theme or your own first words, and how wild. OK writes a poem, * saves it."
