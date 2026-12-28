# Ballads

Not an app: the third voice of Tiny Poet (../TinyPoet). This folder holds its training; data/ and runs/ are not in git.

- `train/books.py` downloads and cleans the books (docs/sources.csv). `train/teacher.py` writes themed ballads with Qwen3-14B and
  merges them; `train/go_pod.sh` runs that and the training on a rented GPU
- Training is TinyPoet/train/train.py with `--root ../../Ballads/train --init runs/v11/best.pt`
- Export: from TinyPoet/train, `export.py ../../Ballads/train/runs/v1/best.pt ballads`
- Only public domain texts, teacher text only from Apache-licensed open models; the parity test must pass after every export
