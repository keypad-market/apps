# The Portable Homer

Not an app of its own: the second voice of Tiny Poet (../TinyPoet). This folder holds its training: train/ (scripts, data/ not in git)
and docs/sources.csv. Read STATUS.md first.

- Training uses ../TinyPoet/train/venv. `train/export.py runs/NAME/best.pt` writes homer.bin and parity-homer.txt into Tiny Poet
- Only public domain texts (translators died by 1955), every source in docs/sources.csv; teacher text only from Apache-licensed open
  models; offensive words stay out of training and of what the app writes; Tiny Poet's parity test must pass after every export
