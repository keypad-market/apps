"""Turn data/raw/*.txt into data/train.txt and data/heldout.txt: prose passages, "#TITLE\n" + paragraphs + "\n".

python clean.py            build both files (counts only are printed)
python clean.py NUMBER     print samples of one book, to read by eye

Verse is reflowed into prose too. Headings, footnotes, notes, speaker names and paragraphs with words from blocklist.txt are left out.
"""
import hashlib, os, random, re, sys
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "..", "TinyPoet", "train"))
from clean import OLD_SENSES, block_regex, body, normalize  # noqa: E402
from get_texts import BOOKS  # noqa: E402

RAW, DATA = os.path.join(HERE, "data", "raw"), os.path.join(HERE, "data")

# Where each book's text really starts: (pattern, which match, counted from 0). Before it: title pages, contents, introductions.
START = {
    2199: (r"^BOOK I\.?$", 0), 1727: (r"^BOOK I\.?$", 0), 1728: (r"^BOOK I\.?$", 0), 3059: (r"^BOOK I\.?$", 0),
    22382: (r"^BOOK THE FIRST", 0), 74231: (r"^CHAPTER I$", 0), 6370: (r"^CHAPTER I$", 0), 348: (r"^THE THEOGONY", 0),
    830: (r"^BOOK I$", 0), 658: (r"^BOOK I:", 0), 73488: (r"^BOOK I$", 0), 15081: (r"^HECUBA\.$", 0),
    27458: (r"^PROMETHEUS CHAINED", 0), 31: (r"^ARGUMENT", 0), 1656: (r"How you, O Athenians", 0),
    79976: (r"^CATH-LODA", 0), 1152: (r"^CHAPTER I\. Of Sigi", 0), 981: (r"^LO, praise", 0),
    5186: (r"^RUNE I\.", 0), 15474: (r"^SECTION I$", 0), 15475: (r"^SECTION I$", 0),
    1497: (r"^I went down yesterday", 0), 1658: (r"^ECHECRATES: Were you", 0),
    **{n: (r"^ *PERSONS OF THE DIALOGUE", 0) for n in (1657, 1600, 1636, 1672, 1643)},
}
# Notes, indexes and the like: skipped until the next heading of the text itself
NOTES = re.compile(r"^(FOOTNOTES?|NOTES?|INDEX|GLOSSARY|APPENDIX|BIBLIOGRAPHY|ERRATA|ENDNOTES)\b[:.]?", re.I)
RESUME = re.compile(r"^(BOOK|CANTO|CHAPTER|SECTION|RUNE|ARGUMENT|PERSONS OF|THE [A-Z ]{4,}$|[A-Z][A-Z ,'-]{5,}\.?$)")
SPEAKER = re.compile(r"^(?:[A-Z][A-Z'-]+(?: [A-Z'-]+)*[.:]|(?:Str|Ant|Ep)\.\s*\d*\.?)\s+")


def paragraphs(number, text):
    """The book's paragraphs as single lines, start to end."""
    text = body(text).replace("\r", "")
    pattern, skip = START[number]
    hits = [m.start() for m in re.finditer(pattern, text, re.M)]
    if len(hits) <= skip:
        raise ValueError(f"{number}: start not found")
    text = text[hits[skip]:]
    text = re.sub(r"[ \t]{3,}\d+[ \t]*$", "", text, flags=re.M)  # line numbers in the margin
    text = re.sub(r"\(ll?\.[^)]*\)|\([\d,]+ lines\)", "", text)  # "(ll. 1-25)"
    text = re.sub(r"\[(?:Illustration|Footnote|Note|Sidenote|Transcriber)[^\]]*\]", " ", text, flags=re.I | re.S)
    text = re.sub(r"\[[^\[\]]{0,200}\]|\{[^{}]{0,200}\}", " ", text, flags=re.S)  # footnote marks, line numbers, short notes
    if number in (22382, 15081, 27458):  # Buckley's footnote numbers stand loose in the line
        text = re.sub(r"(?<=[\w,;:.!?'\"’”]) \d{1,3}(?=\s)", "", text)
    if number in (22382, 15081, 27458):  # Buckley's footnote numbers stand loose in the line
        text = re.sub(r"(?<=[\w,;:.!?'\"’”]) \d{1,3}(?=\s)", "", text)
    in_notes = False
    for block in re.split(r"\n\s*\n", text):
        lines = [l.strip() for l in block.split("\n") if l.strip()]
        if not lines:
            continue
        if re.match(r"Footnote \d+:", lines[0]):  # one note in the middle of the text
            continue
        if NOTES.match(lines[0]):
            in_notes = True
            continue
        if in_notes:
            if not (len(lines) == 1 and RESUME.match(lines[0])):
                continue
            in_notes = False
        if block.startswith(("      ", "\t")) and len(lines) == 1:  # centred headings
            continue
        joined = " ".join(lines)
        if re.match(r"\s*(\(\d+\)|\d+[.):\]]|\*)", joined) or len(re.findall(r"\d", joined)) > 3:  # footnotes, verse refs
            continue
        joined = SPEAKER.sub("", joined)
        joined = re.sub(r"(?<=[a-z,;:.!?'\"])\d+", "", joined)  # footnote numbers stuck to words
        joined = " ".join(normalize(joined).split())
        letters = [c for c in joined if c.isalpha()]
        if len(joined) < 40 or not letters or sum(c.isupper() for c in letters) > 0.3 * len(letters):
            continue
        yield joined


def passages(paras, rng):
    """Paragraphs joined into passages of about 1,200 to 2,000 letters; long ones are cut at sentence ends."""
    pieces = []
    for p in paras:
        if len(p) <= 900:
            pieces.append(p)
            continue
        part = ""
        for s in re.split(r"(?<=[.!?]['\"]) |(?<=[.!?]) ", p):
            part += (" " if part else "") + s
            if len(part) >= 600:
                pieces.append(part)
                part = ""
        if part:
            pieces.append(part)
    cur, size, want = [], 0, rng.randint(1200, 2000)
    for p in pieces:
        cur.append(p)
        size += len(p)
        if size >= want:
            yield cur
            cur, size, want = [], 0, rng.randint(1200, 2000)
    if size >= 300:
        yield cur


def load_blocklist():
    words = [l.strip() for l in open(os.path.join(HERE, "blocklist.txt"), encoding="utf-8") if l.strip() and l[0] != "#"]
    return block_regex([w for w in words if w.replace("*", "") not in OLD_SENSES])


def book(number):
    text = open(os.path.join(RAW, f"{number}.txt"), encoding="utf-8", errors="replace").read()
    return list(paragraphs(number, text))


def main():
    bad, out, count, seen = load_blocklist(), {"train": [], "heldout": []}, Counter(), set()
    for number, title, _, cap in BOOKS:
        paras = []
        for p in book(number):
            if bad.search(p.lower()):
                count["paragraphs with an offensive word"] += 1
            else:
                paras.append(p)
        used = 0
        for pas in passages(paras, random.Random(number)):
            text = "\n\n".join(pas)
            key = hashlib.md5(re.sub(r"[^a-z]", "", text.lower()).encode()).hexdigest()
            if key in seen:
                continue
            if cap and used + len(text) > cap:
                break
            seen.add(key)
            used += len(text)
            part = "heldout" if key.startswith(("0", "1")) and int(key[1], 16) < 8 else "train"  # about 3%
            out[part].append(f"#{title}\n{text}\n")
        count[title] += used
    for part, items in out.items():
        random.Random(1).shuffle(items)
        with open(os.path.join(DATA, part + ".txt"), "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(items))
    print(dict(count))
    print("train:", sum(map(len, out["train"])), "letters,", len(out["train"]), "passages; heldout:", len(out["heldout"]))


if __name__ == "__main__":
    if len(sys.argv) > 1:
        p = book(int(sys.argv[1]))
        print(len(p), "paragraphs,", sum(map(len, p)), "letters")
        for x in p[:3] + random.Random(0).sample(p, min(5, len(p))) + p[-3:]:
            print("-", x[:300])
    else:
        main()
