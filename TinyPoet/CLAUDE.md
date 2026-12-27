# Tiny Poet

A poetry model of 2.7 million numbers, trained on this PC from public domain poems, that writes poems on the TCL Flip 2. Read STATUS.md
first. The rules for all apps are in ../NEW-APPS.md; idea 7 in ../ideas.txt is the brief.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- An optimized copy for the phone, signed with the debug key: `gradlew assembleRelease -PtestCopy` (same ID as the debug build). Measure
  speed with this one: the debug build is much slower. It replaces app-release-unsigned.apk, which signing needs: run a plain
  `gradlew assembleRelease` again before handing over
- ../Shared is a module other apps also build in: RowsView.kt (the list screen) and Dialogs.kt

App: Model.kt (the transformer in plain Kotlin, matrices shared over 4 cores), Poet.kt (sampling, the word filter, the writing loop),
Poems.kt (saved poems), PoemView.kt (the screen), SavedView.kt, MainActivity.kt (worker thread, menus).
assets/poet.bin is the model, assets/blocklist.txt the filter's words, both made in train/.

Training, in train/ with its own venv (PyTorch for CUDA 11.8 on the Quadro M2000M; not in git, nor is data/). The owner wants venv,
data and runs kept (2026-12-27): never delete them:
1. `python get_books.py --get`: chooses the books (docs/sources.csv) and downloads them to data/raw
2. `python clean.py`: data/train.txt, data/heldout.txt and blocklist.txt
3. `python train.py NAME --hours H`: runs/NAME, resumes after a stop
4. `python sample.py runs/NAME/best.pt` reads poems and checks for copied runs of 8 words; `python markov.py` is the comparison
5. `python export.py runs/NAME/best.pt`: writes assets/poet.bin and test/resources/parity.txt; then copy blocklist.txt to the assets

Never weaken: the model runs only on the worker thread; the parity test (Kotlin = PyTorch) must pass after every export; only poems in the
public domain, every source in docs/sources.csv; offensive words stay out of training and of what the app writes.
