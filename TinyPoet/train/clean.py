"""Turn data/raw/*.txt into data/train.txt and data/heldout.txt.

Each poem becomes "#TITLE\n" + stanzas separated by blank lines + "\n". The title is what the app prompts with.
Prose, contents pages, notes, duplicates and poems with words from blocklist.txt are left out; only counts are printed.
"""
import hashlib, json, os, re, unicodedata
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
RAW, DATA, LISTS = (os.path.join(HERE, "data", d) for d in ("raw", "", "wordlists"))
BLOCKLIST = os.path.join(HERE, "blocklist.txt")
CHARS = set("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ .,;:!?'-\n")
REPLACE = {"’": "'", "‘": "'", "“": "'", "”": "'", '"': "'", "—": "-", "–": "-", "--": "-", "_": "", "æ": "ae", "Æ": "Ae",
           "œ": "oe", "Œ": "Oe"}  # one quote mark and one dash: fewer characters for a tiny model
# Kept in training text only, for their old innocent senses (a rooster, a dike, "among", the flower, conversation...).
# The app's filter still blocks them in what the model writes.
OLD_SENSES = {"cock", "cocks", "bondage", "grope", "sex", "suck", "sucks", "fingered", "fingering", "dyke", "mong", "dick",
              "intercourse", "pansy", "butt", "escort", "jesus christ", "golden shower", "xx", "smut", "horny", "cum"}
# Phrases on the lists only because of porn searches; harmless in a poem ("a girl on the hill", "taste my wine").
# Taken out of both lists. Every word that is offensive by itself stays.
INNOCENT = {"big black", "girl on", "taste my", "tied up", "hard core", "pleasure chest", "tainted love", "tight white", "frolic me",
            "how to kill", "how to murder", "sultry women", "violet wand", "switch hitter", "collared", "domination"}
ROMAN = re.compile(r"^[IVXLC]+\.?$")


def make_blocklist():
    """Both lists, whole words. dsojevic severity 1 words that aren't slurs (hell, damn, christ...) are allowed: classic poems use them."""
    words = {w.strip().lower() for w in open(os.path.join(LISTS, "ldnoobw-en.txt"), encoding="utf-8") if w.strip()}
    allowed = set()
    for entry in json.load(open(os.path.join(LISTS, "dsojevic-en.json"), encoding="utf-8")):
        terms = set(entry["match"].split("|"))
        if entry["severity"] == 1 and "racial" not in entry.get("tags", []):
            allowed |= terms
        else:
            words |= terms
    words = sorted(w for w in words - allowed - INNOCENT if w and all(c.isalpha() or c in " *-'" for c in w))
    with open(BLOCKLIST, "w", encoding="utf-8", newline="\n") as f:
        f.write("# Whole words or phrases, lowercase. * repeats the letter before it. From LDNOOBW (CC BY 4.0) and\n"
                "# dsojevic/profanity-list (MIT). Made by clean.py; the app reads the same file.\n")
        f.write("\n".join(words) + "\n")
    return words


def block_regex(words):
    parts = [re.escape(w).replace(r"\*", "+") for w in words]  # "a*" in the list means one or more a
    return re.compile(r"(?<![a-z])(" + "|".join(sorted(parts, key=len, reverse=True)) + r")(?![a-z])")


def normalize(line):
    for a, b in REPLACE.items():
        line = line.replace(a, b)
    line = unicodedata.normalize("NFKD", line)
    return "".join(c for c in line if c in CHARS)


def body(text):
    text = text.lstrip("\ufeff").replace("\r\n", "\n")
    start = re.search(r"\*\*\* ?START OF.*\n", text)
    end = re.search(r"\*\*\* ?END OF", text)
    text = text[start.end() if start else 0:end.start() if end else len(text)]
    text = re.sub(r"\[[^\]]*\]", "", text, flags=re.S)  # [Illustration], [Footnote ...], [Sidenote]
    return text


def is_title(line):
    s = line.strip()
    letters = [c for c in s if c.isalpha()]
    return 2 <= len(letters) and len(s) <= 50 and s.upper() == s and not s.startswith("'")


def poems(text):
    """Yield (title, [stanza, ...]) from one book."""
    title, stanzas = None, []
    for block in re.split(r"\n\s*\n", text):
        raw = [l.rstrip() for l in block.split("\n") if l.strip()]
        if not raw:
            continue
        if len(raw) <= 2 and all(is_title(l) or ROMAN.match(l.strip()) for l in raw):
            heading = " ".join(normalize(l.strip()) for l in raw if not ROMAN.match(l.strip())).strip(" .")
            if heading:  # a new title starts a new poem; a bare roman numeral is a part of the same poem
                if stanzas:
                    yield title, stanzas
                title, stanzas = heading, []
            continue
        digits = sum(bool(re.search(r"\d", l)) for l in raw)
        lengths = [len(l.strip()) for l in raw]
        caps = sum(any(c.isalpha() for c in l) and l.upper() == l for l in raw)  # contents pages, dedications
        prose = sum(55 <= n <= 80 for n in lengths) >= 0.7 * len(raw) and len(raw) >= 3 and \
            sum(l.startswith(" ") for l in raw) <= len(raw) // 3
        if digits * 3 >= len(raw) or caps * 2 >= len(raw) or prose or max(lengths) > 90 or "...." in block or "Gutenberg" in block:
            continue
        lines = [re.sub(r" +", " ", normalize(l.strip())).strip() for l in raw]
        lines = [l for l in lines if any(c.isalpha() for c in l)]
        if lines:
            stanzas.append("\n".join(lines))
    if stanzas:
        yield title, stanzas


def main():
    words = make_blocklist()
    bad = block_regex([w for w in words if w.replace("*", "") not in OLD_SENSES])  # "di*ck" is the same word as "dick"
    seen, out = set(), {"train": [], "heldout": []}
    count = Counter()
    for name in sorted(os.listdir(RAW)):
        if not name.endswith(".txt"):
            continue
        text = body(open(os.path.join(RAW, name), encoding="utf-8", errors="replace").read())
        for title, stanzas in poems(text):
            text = "\n\n".join(stanzas)
            if len(text) < 80:
                count["too short"] += 1
                continue
            key = re.sub(r"[^a-z]", "", text.lower())[:300]
            if key in seen:
                count["duplicate"] += 1
                continue
            seen.add(key)
            if bad.search((title or "").lower() + "\n" + text.lower()):
                count["offensive word"] += 1
                continue
            part = "heldout" if hashlib.md5(key.encode()).digest()[0] < 8 else "train"  # about 3%
            out[part].append("#" + (title or "UNTITLED")[:40] + "\n" + text + "\n")
            count[part] += 1
    for part, items in out.items():
        with open(os.path.join(DATA, part + ".txt"), "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(items))
    chars = Counter("".join(out["train"]))
    print(dict(count), "blocklist:", len(words), "entries")
    print("train chars:", sum(chars.values()), "distinct:", len(chars))


if __name__ == "__main__":
    main()
