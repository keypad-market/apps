# Thumb Index: status

## Where we are
Version 1.0, first version. Published 2026-12-26. The name: the notches in the edge of a big dictionary.

## Choices
- Sources and why: docs/notes.md. The dictionary itself is CC BY-SA 4.0, because parts of it are
- Every word has its whole article in the file, so opening one unpacks a single block of 32 kB
- One word is always selected in an article. The arrows move it and the text follows, so reading and picking a word are the same thing
- Back in the search box erases, as the phone's keyboard does it; in an empty box it closes the app
- The part of speech with the most meanings comes first. It is a guess, but a good one: run is a verb first

## Measured on the phone (optimized)
- APK 10.5 MB, limit 25. Memory 31 MB with a long article
- Suggestions 1 to 14 ms after a letter, with spelling correction 44 to 68 ms. An article 2 to 35 ms (run, the longest kind)

## Tested
- Unit tests with the real file: every 97th word is found, every 211th article can be read, 19 common misspellings, base forms, and that the fast
  spelling search gives exactly what a plain one gives. 100 everyday words have an article
- The whole list of the words of the day, about 2,250, was read once
- By keys: search, "did you mean", ran leading to run, picking words, Back to the same place, history, favorites, restart

## Not tested, or weak
- About 2% of the 5,000 most used words are missing: first names, companies and slang
- No pronunciation. WordNet's definitions are sometimes learned; its order of parts of speech is guessed

## Store text
Offline dictionary and thesaurus: 150,000 words with examples and synonyms.
Category: Tools

## Release notes 1.0
An English dictionary and thesaurus that needs no connection. Type a word, pick any word in an article to look that up, save favorites with *.
