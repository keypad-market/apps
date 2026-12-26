# Notes

## The engine and the models (looked up 2026-12-26)
- github.com/DavidVentura/offline-translator 0.9.0 (GPL 3+): 35.5 MB, 196 MB idle, can't be set up with keys. Only its engine is used here
- slimt is GPL 2 or later; with Apache 2.0 parts (ruy, sentencepiece) that means GPL 3. slimt-sys says MIT in Cargo.toml
- Models: MPL 2.0, https://github.com/mozilla/translations. List: storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/db/models.json
- File sizes and md5: storage.googleapis.com/storage/v1/b/BUCKET/o/PATH. The unpacked size is the last 4 bytes of a gzip file
- COMET scores against Google, Microsoft, NLLB, OPUS-MT: mozilla/firefox-translations-models, evaluation/comet-results.json. Within about 2% of Google
- Chinese and Japanese can have two vocabularies ("target"). Croatian, Serbian and Bosnian share the model into English
- One worker is as fast as four for one sentence. A sentence over 128 tokens is cut by slimt

## The phone
- After delete, Android's allocator kept 86 MB in the app: `mallopt(M_PURGE, 0)` in jni.cpp gives it back
- The first OK takes the T9 word, the next one translates. * is taken before the keyboard sees it (PageView.onKeyPreIme)
- The release of the OK that opened a result arrives in the result: PageView ignores presses that began before it was shown
