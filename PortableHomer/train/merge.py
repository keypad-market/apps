"""Append the teacher's texts to both apps' data/train.txt. Run once on the pod after teacher.py; heldout.txt stays real text only.

python merge.py          appends (originals kept as data/train-books.txt)
python merge.py test     self-check of the cleaning
"""
import json, os, re, shutil, sys

HERE = os.path.dirname(os.path.abspath(__file__))
POET = os.path.join(HERE, "..", "..", "TinyPoet", "train")
sys.path.insert(0, POET)
from clean import OLD_SENSES, block_regex, normalize  # noqa: E402


def tidy(text):
    """The app's characters only, blank lines between paragraphs, no title line or markdown the teacher may add."""
    lines = [" ".join(normalize(l.replace("*", "")).split()) for l in text.strip().split("\n")]
    while lines and (not lines[0] or (len(lines[0]) < 60 and (lines[0].isupper() or lines[0].lower().startswith(("title", "the lament"))))):
        lines.pop(0)
    return re.sub(r"\n{3,}", "\n\n", "\n".join(lines)).strip()


def merge(jsonl, folder):
    words = [l.strip() for l in open(os.path.join(folder, "blocklist.txt"), encoding="utf-8") if l.strip() and l[0] != "#"]
    bad = block_regex([w for w in words if w.replace("*", "") not in OLD_SENSES])
    seen, out = set(), []
    for line in open(jsonl, encoding="utf-8"):
        r = json.loads(line)
        text = tidy(r["text"])
        key = re.sub(r"[^a-z]", "", text.lower())[:200]
        if len(text) >= 80 and key not in seen and not bad.search(text.lower()):
            seen.add(key)
            out.append(f"#{r['title']}\n{text}\n")
    train = os.path.join(folder, "data", "train.txt")
    books = os.path.join(folder, "data", "train-books.txt")
    if not os.path.exists(books):
        shutil.copy(train, books)
    with open(train, "w", encoding="utf-8", newline="\n") as f:
        f.write(open(books, encoding="utf-8").read() + "\n" + "\n".join(out))
    n, share = sum(map(len, out)), os.path.getsize(books)
    print(f"{jsonl}: {len(out)} texts, {n} letters, {100 * n / (n + share):.0f}% of the training text")


if __name__ == "__main__":
    if sys.argv[1:] == ["test"]:
        assert tidy("**THE SEA**\n\n“O sea,” he said—\nand wept.\n\n\n\nThen 12 ships") == '\'O sea,\' he said-\nand wept.\n\nThen ships'
        print("ok")
    else:
        merge(os.path.join(HERE, "data", "teacher_homer.jsonl"), HERE)
        merge(os.path.join(HERE, "data", "teacher_poems.jsonl"), POET)
