"""Download the ballad books and turn them into data/train.txt and data/heldout.txt, in Tiny Poet's format.

python books.py          download, clean, write docs/sources.csv
python books.py NUMBER   print a few ballads of one book
"""
import csv, hashlib, os, random, re, sys, time
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
POET = os.path.join(HERE, "..", "..", "TinyPoet", "train")
sys.path.insert(0, POET)
from clean import OLD_SENSES, block_regex, body, poems  # noqa: E402
from get_books import fetch  # noqa: E402

RAW, DATA = os.path.join(HERE, "data", "raw"), os.path.join(HERE, "data")
# number, collection, editor (died)
BOOKS = [("44593", "The Oxford Book of Ballads", "Arthur Quiller-Couch (1944)"),
         ("1054", "A Collection of Ballads", "Andrew Lang (1912)"),
         ("2831", "A Bundle of Ballads", "Henry Morley (1894)"),
         ("649", "Ancient Poems, Ballads and Songs of the Peasantry of England", "Robert Bell (1867)"),
         ("45241", "Popular British Ballads, volume 1", "R. Brimley Johnson (1932)"),
         ("45242", "Popular British Ballads, volume 2", "R. Brimley Johnson (1932)"),
         ("45243", "Popular British Ballads, volume 3", "R. Brimley Johnson (1932)"),
         ("45244", "Popular British Ballads, volume 4", "R. Brimley Johnson (1932)"),
         ("1030", "The Cavalier Songs and Ballads of England", "Charles Mackay (1889)"),
         ("56926", "Robin Hood: the ancient poems, songs and ballads", "Joseph Ritson (1803)"),
         ("21300", "Cowboy Songs and Other Frontier Ballads", "John A. Lomax (1948)")]


def ballads(number):
    text = body(open(os.path.join(RAW, number + ".txt"), encoding="utf-8", errors="replace").read())
    text = re.sub(r"(?m)[ \t]{3,}\d+[ \t]*$", "", text)  # line numbers in the margin
    text = re.sub(r"(?m)^([ \t]*)\d+\.[ \t]+", r"\1", text)  # stanza numbers
    if number == "44593":  # titles are "_75. Sir Patrick Spens_"; footnotes follow each ballad
        text = text[re.search(r"(?m)^_1\. ", text).start():]
        text = re.sub(r"(?s)FOOTNOTES:.*?(?=\n_\d+\. |\Z)", "\n\n", text)
        text = re.sub(r"(?m)^\s*_[IVX]+\..*_\s*$", "", text)  # parts of one ballad
        text = re.sub(r"(?m)^_\d+\. (.*)_$", lambda m: m[1].upper(), text)
    lines = [l for l in text.split("\n")]
    doubled = sum(bool(a.strip()) and not b.strip() for a, b in zip(lines, lines[1:])) > 0.7 * sum(bool(l.strip()) for l in lines)
    if doubled:  # a blank line after every line: stanzas are parted by more than one
        text = re.sub(r"(?<!\n)\n[ \t]*\n(?![ \t]*\n)", "\n", re.sub(r"\n[ \t]+(?=\n)", "\n", text))
    text = re.sub(r"(?m)^[ \t]*\(_.*?\)[ \t]*$", "", text, flags=re.S)  # word glosses between stanzas
    found = {}  # one ballad's parts stay together under its title
    last = None
    for title, stanzas in poems(text.replace("|", "")):
        if title and re.match(r"(THE )?(FIRST|SECOND|THIRD|PART|FYTTE|FIT)\b", title):
            title = last
        if not title or re.match(r"(FOOT)?NOTES?|APPENDIX|GLOSSARY|INTRODUCTION|PREFACE|CONTENTS|INDEX", title):
            continue
        last = title
        # verse only: notes and introductions are long lines or lone paragraphs
        verse = [s for s in stanzas if 3 <= s.count("\n") + 1 <= 24 and max(map(len, s.split("\n"))) <= 62]
        found.setdefault(title[:40], []).extend(verse)
    for title, verse in found.items():
        if len(verse) >= 3:
            yield title, "\n\n".join(verse)


def main():
    os.makedirs(RAW, exist_ok=True)
    for number, _, _ in BOOKS:
        path = os.path.join(RAW, number + ".txt")
        if not os.path.exists(path):
            data = fetch(number)
            with open(path, "wb") as f:
                f.write(data)
            time.sleep(2)
    with open(os.path.join(HERE, "..", "docs", "sources.csv"), "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f)
        w.writerow(["number", "title", "editor (died)", "link"])
        w.writerows((*b, "https://www.gutenberg.org/ebooks/" + b[0]) for b in BOOKS)
    words = [l.strip() for l in open(os.path.join(POET, "blocklist.txt"), encoding="utf-8") if l.strip() and l[0] != "#"]
    bad = block_regex([w for w in words if w.replace("*", "") not in OLD_SENSES])
    seen, out, count = set(), {"train": [], "heldout": []}, Counter()
    for number, name, _ in BOOKS:
        for title, text in ballads(number):
            key = re.sub(r"[^a-z]", "", text.lower())[:200]
            if key in seen or bad.search((title + "\n" + text).lower()):
                count["duplicate or offensive"] += 1
                continue
            seen.add(key)
            out["heldout" if hashlib.md5(key.encode()).digest()[0] < 10 else "train"].append(f"#{title}\n{text}\n")
            count[number] += 1
    for part, items in out.items():
        with open(os.path.join(DATA, part + ".txt"), "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(items))
        print(part, len(items), "ballads,", sum(map(len, items)), "letters")
    print(dict(count))


if __name__ == "__main__":
    if sys.argv[1:]:
        for t, text in (lambda b: random.sample(b, min(3, len(b))))(list(ballads(sys.argv[1]))):
            print("#" + t + "\n" + text[:600] + "\n")
    else:
        main()
