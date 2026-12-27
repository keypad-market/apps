# Notes

## Sources compared (2026-12-26)
Coverage of the most used English words (wordfreq list, regular forms counted):

| | top 5,000 | top 20,000 | top 50,000 | words | text, compressed | license |
|---|---|---|---|---|---|---|
| Open English WordNet 2026 with names, plus Simple Wiktionary | 98.2% | 91.5% | 79.2% | 154,000 | 8.3 MB | CC BY 4.0 and CC BY-SA 4.0 |
| English Wiktionary, extracted by kaikki.org | 98.5% | 97% | 92.5% | 742,000 | 47 MB with one example each | CC BY-SA 4.0 |

Chosen: WordNet. Wiktionary alone is twice the size limit, and its extra words are mostly names, slang and rare senses. WordNet also has synonyms and
antonyms for each meaning. What WordNet lacks by design (the, with, they, and) comes from Simple English Wiktionary.

- https://github.com/globalwordnet/english-wordnet, releases, the "plus" JSON: entries-*.json (words, irregular forms, senses) and synsets by topic
- https://kaikki.org/dictionary/English/: one JSON per line, 534 MB gz
- wordfreq 3.1.1: `zipf_frequency(word, "en")`, 0 to 8. For phrases it is far too high
