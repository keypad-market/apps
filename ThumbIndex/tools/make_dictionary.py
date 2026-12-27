"""Makes app/src/main/assets/dictionary.bin from its sources. Needs Python 3.9 and "pip install wordfreq==3.1.1".

    python tools/make_dictionary.py CACHE_FOLDER        downloads what is missing (20 MB) and writes the file

Sources and licenses are in app/src/main/assets/licenses.txt. The format is described above write_file() and is read by Dictionary.kt.
"""
import bz2, collections, glob, html, json, os, random, re, struct, sys, unicodedata, urllib.request, zipfile, zlib
import wordfreq

EDITION = "2026"
WORDNET = f"https://github.com/globalwordnet/english-wordnet/releases/download/{EDITION}-edition/english-wordnet-{EDITION}-plus-json.zip"
WIKTIONARY = "https://dumps.wikimedia.org/simplewiktionary/latest/simplewiktionary-latest-pages-articles.xml.bz2"
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "app", "src", "main", "assets", "dictionary.bin")

POS = {"n": "noun", "v": "verb", "a": "adjective", "s": "adjective", "r": "adverb"}
# WordNet has no such words at all.
CLOSED = {"pronoun", "determiner", "preposition", "conjunction", "interjection", "contraction", "article", "expression"}
OPEN = {"noun", "verb", "adjective", "adverb", "abbreviation"}
SAME = {"coordinator": "conjunction", "subordinator": "conjunction", "initialism": "abbreviation", "acronym": "abbreviation", "phrase": "expression"}

# Written for this app, because neither source has them.
OWN = {
    **{a: ("contraction", f"Short for \"{b}\".") for a, b in {
        "I'm": "I am", "I'll": "I will", "I'd": "I had\" or \"I would", "I've": "I have", "you're": "you are", "you'll": "you will",
        "you'd": "you had\" or \"you would", "you've": "you have", "he's": "he is\" or \"he has", "he'll": "he will", "he'd": "he had\" or \"he would",
        "she's": "she is\" or \"she has", "she'll": "she will", "she'd": "she had\" or \"she would", "it's": "it is\" or \"it has",
        "it'll": "it will", "it'd": "it had\" or \"it would", "we're": "we are", "we'll": "we will", "we'd": "we had\" or \"we would",
        "we've": "we have", "they're": "they are", "they'll": "they will", "they'd": "they had\" or \"they would", "they've": "they have",
        "that's": "that is\" or \"that has", "there's": "there is\" or \"there has", "what's": "what is\" or \"what has",
        "who's": "who is\" or \"who has", "where's": "where is\" or \"where has", "here's": "here is", "let's": "let us", "isn't": "is not",
        "aren't": "are not", "wasn't": "was not", "weren't": "were not", "don't": "do not", "doesn't": "does not", "didn't": "did not",
        "haven't": "have not", "hasn't": "has not", "hadn't": "had not", "won't": "will not", "wouldn't": "would not", "can't": "cannot",
        "couldn't": "could not", "shouldn't": "should not", "mustn't": "must not", "needn't": "need not", "would've": "would have",
        "could've": "could have", "should've": "should have", "might've": "might have", "y'all": "you all"}.items()},
    **{w: ("interjection", d) for w, d in {
        "ah": "Shows that you understand something, or that you are pleased or surprised.", "aw": "Shows pity, disappointment, or that something is sweet.",
        "eh": "Asks for agreement, or asks someone to say something again.", "huh": "Shows surprise, or asks someone to say something again.",
        "uh": "Fills a pause while you think of what to say.", "um": "Fills a pause while you think of what to say.",
        "ugh": "Shows disgust or annoyance.", "haha": "Shows laughter in writing.", "hmm": "Shows that you are thinking or are not sure.",
        "yay": "Shows joy.", "oops": "Shows that you made a small mistake.", "ouch": "Shows sudden pain.", "yikes": "Shows surprise or alarm."}.items()},
}
# What the sources lack or say badly, such as "can" as a helping verb. Definition and example.
BETTER = {
    "can": ("helping verb", [("To be able to.", "She can swim."), ("To be allowed to.", "You can go now."), ("Used to ask for something.", "Can you help me?")]),
    "will": ("helping verb", [("Shows that something is going to happen.", "It will rain tomorrow."), ("Shows that someone wants or agrees to do something.", "I will help you."),
                              ("Used to ask for something politely.", "Will you close the door?")]),
    "may": ("helping verb", [("Shows that something is possible.", "It may snow tonight."), ("To be allowed to.", "May I come in?"),
                             ("Shows a wish.", "May you live long.")]),
    "might": ("helping verb", [("Shows that something is possible, but not sure.", "I might be late.")]),
    "must": ("helping verb", [("To have to.", "You must stop at a red light."), ("Shows that something is almost certainly true.", "You must be tired.")]),
    "shall": ("helping verb", [("Used to offer or suggest something.", "Shall we go?"), ("Will, in formal language.", "We shall see.")]),
    "for": ("preposition", [("Meant to be given to, or used by.", "a present for you"), ("Shows a purpose.", "a knife for bread"), ("Shows how long or how far.", "We walked for an hour."),
                            ("Shows a price or an exchange.", "I bought it for ten dollars."), ("In favor of.", "Who is for the plan?"), ("Because of.", "famous for its beaches")]),
    "not": ("adverb", [("Makes a word or sentence mean the opposite.", "I am not tired."), ("Stands for a whole sentence that is not true.", "I hope not.")]),
    "are": ("verb", [("A form of the verb be, used with you, we and they.", "You are early.")]),
    "like": ("preposition", [("Similar to; in the same way as.", "It tastes like honey."), ("Such as.", "fruit like apples and pears")]),
    "but": ("conjunction", [("Joins two ideas that are different or surprising together.", "small but strong"), ("Except.", "everyone but me")]),
    "of": ("preposition", [("Belonging to, or being a part of.", "the roof of the house"), ("Made from.", "a crown of gold"),
                           ("Containing.", "a cup of tea"), ("About; having to do with.", "stories of the sea"),
                           ("Shows an amount, a number or an age.", "a boy of ten"), ("Shows the cause.", "She was tired of waiting.")]),
    "he": ("pronoun", [("The man, boy or male animal that was mentioned before.", "Tom is late because he missed the bus."),
                       ("Any person, in older writing.", "He who laughs last laughs longest.")]),
    "she": ("pronoun", [("The woman, girl or female animal that was mentioned before.", "Anna says she is coming."),
                        ("A ship, a car or a country, seen with affection.", "She sails at noon.")]),
}
WORDS_PER_BLOCK = 64
ARTICLE_BLOCK = 32 * 1024


def fold(word):
    """What is compared while typing. Dictionary.kt has the same function."""
    plain = "".join(c for c in unicodedata.normalize("NFD", word.lower()) if not unicodedata.combining(c))
    plain = re.sub(r"['’.]", "", plain)
    return re.sub(r"[^a-z0-9]+", " ", plain).strip()


def base_forms(word):
    """What a regular form can come from. The same as baseForms in Dictionary.kt."""
    found = []
    def ending(end, *instead):
        if word.endswith(end) and len(word) - len(end) >= 2:
            found.extend(word[:-len(end)] + i for i in instead)
    ending("ies", "y", "ie")
    ending("ves", "f", "fe")
    ending("es", "e", "")
    if not word.endswith("ss"):
        ending("s", "")
    for end in ("ed", "ing", "er", "est"):
        stem = word[:-len(end)]
        if not word.endswith(end) or len(stem) < 2:
            continue
        if len(stem) > 2 and stem[-1] == stem[-2]:
            found.append(stem[:-1])
        if end != "ing" and stem.endswith("i"):
            found.append(stem[:-1] + "y")
        if end == "ing" and stem.endswith("y"):
            found.append(stem[:-1] + "ie")
        found += [stem, stem + "e"]
    return found


def fetch(url, folder):
    path = os.path.join(folder, url.rsplit("/", 1)[1])
    if not os.path.exists(path):
        print("downloading", url)
        urllib.request.urlretrieve(url, path + ".part")
        os.rename(path + ".part", path)
    return path


# === WordNet ===

def read_wordnet(path):
    words, synsets = {}, {}
    with zipfile.ZipFile(path) as z:
        for name in z.namelist():
            base = os.path.basename(name)
            if not base.endswith(".json") or base.startswith("frames"):
                continue
            data = json.loads(z.read(name).decode("utf-8"))
            (words if base.startswith("entries-") else synsets).update(data)
    return words, synsets


def tidy(text):
    return re.sub(r"\s+", " ", text).strip()


OFFENSIVE = re.compile(
    r"\b(offensive|vulgar|obscen\w*|slur|disparag\w*|derogatory|insulting|taboo|profan\w*|ethnic|racis\w*|sex\w*|intercourse|genital\w*|"
    r"penis|vagina\w*|testic\w*|breasts?|buttocks|anus|anal|rectum|feces|excrement|excret\w*|defecat\w*|urin\w*|semen|erotic\w*|orgasm|"
    r"prostitut\w*|pornograph\w*|rape\w*|incest\w*|homosexual\w*|lesbian|masturbat\w*|nud\w*|naked|kill\w*|murder\w*|suicid\w*|corpse|"
    r"slave\w*|nazi\w*|tortur\w*|execut\w*|genocid\w*|drug|heroin|cocaine|abort\w*)\b", re.I)


def wordnet_articles(words, synsets):
    sense_word = {s["id"]: w for w, e in words.items() for p in e.values() for s in p["sense"]}
    rude_ids = {i for i, s in synsets.items()
                if any(m in ("vulgarism", "obscenity", "dirty word", "ethnic slur", "disparagement", "derogation") for m in s["members"])}
    articles, forms, rude = {}, collections.defaultdict(list), set()
    for word, entry in words.items():
        parts = collections.OrderedDict()
        for pos, data in entry.items():
            name = POS[pos[0]]
            for form in data.get("form", []):
                forms[form].append(word)
            for sense in data["sense"]:
                s = synsets[sense["synset"]]
                item = {"D": tidy("; ".join(s["definition"]))}
                examples = [tidy(x if isinstance(x, str) else x["text"]) for x in s.get("example", [])]
                # The one that has the word itself, else the first.
                examples.sort(key=lambda x: word.lower()[:4] not in x.lower())
                item["E"] = examples[:2]
                item["S"] = [m for m in s["members"] if m != word]
                item["A"] = list(dict.fromkeys(sense_word[a] for a in sense.get("antonym", []) if a in sense_word))
                near = []
                for other in s.get("similar", []) + s.get("also", []):
                    near += [m for m in synsets[other]["members"][:2] if m != word and m not in item["S"]]
                item["N"] = list(dict.fromkeys(near))[:10]
                parts.setdefault(name, []).append(item)
                marked = set(s.get("exemplifies", [])) & rude_ids
                for x in sense.get("exemplifies", []):
                    marked |= {x} & rude_ids
                    if sense_word.get(x) in ("vulgarism", "obscenity", "dirty word", "ethnic slur", "disparagement", "derogation"):
                        marked.add(x)
                if marked:
                    rude.add(word)
        # The part of speech with the most meanings is nearly always the usual one: run is a verb first.
        articles[word] = collections.OrderedDict(sorted(parts.items(), key=lambda p: -len(p[1])))
    return articles, forms, rude


# === Simple English Wiktionary ===

NAMED = {"negative of": "Negative of", "plural of": "Plural of", "other spelling of": "Another spelling of", "short for": "Short for"}


def clean(text):
    text = re.sub(r"\{\{(negative of|plural of|other spelling of|short for)\|([^{}|]*)[^{}]*\}\}",
                  lambda m: NAMED[m[1].lower()] + ' "' + m[2] + '".', text, flags=re.I)
    text = re.sub(r"<ref.*?(</ref>|/>)", "", text, flags=re.S)
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    for _ in range(4):
        text = re.sub(r"\{\{(?:w|l|term|m)\|(?:en\|)?([^{}|]*)[^{}]*\}\}", r"\1", text)
        text = re.sub(r"\{\{[^{}]*\}\}", "", text)
    text = re.sub(r"\[\[(?:[^\[\]|]*\|)?([^\[\]|]*)\]\]", r"\1", text)
    text = re.sub(r"\[https?:\S+ ?([^\]]*)\]", r"\1", text)
    text = html.unescape(re.sub(r"<[^>]+>", "", text)).replace("'''", "").replace("''", "")
    text = tidy(text)
    text = re.sub(r"^((\(\s*\)|[;:,.])\s*)+", "", text)
    return re.sub(r"\s+([,.;:!?])", r"\1", text)


FORM_OF = re.compile(r"\b(plural|past tense|past participle|present participle|third.person|comparative|superlative|simple past)\b.*\bof\b", re.I)


def wiktionary_articles(path):
    text = bz2.open(path, "rt", encoding="utf-8").read()
    for m in re.finditer(r"<title>([^<]*)</title>\s*<ns>0</ns>.*?<text[^>]*>(.*?)</text>", text, re.S):
        word, page = html.unescape(m[1]), html.unescape(m[2])
        if not re.fullmatch(r"[A-Za-z][A-Za-z' .-]*", word):
            continue
        parts = collections.OrderedDict()
        for section in re.finditer(r"^==+ *([A-Za-z ]+?) *\d*==+ *$(.*?)(?=^==|\Z)", page, re.S | re.M):
            pos = section[1].strip().lower()
            pos = SAME.get(pos, pos)
            if pos not in CLOSED | OPEN:
                continue
            items = []
            for line in section[2].split("\n"):
                line = line.strip()
                if re.match(r"#[:*]+", line):
                    example = clean(re.sub(r"^#[:*]+", "", line))
                    if items and len(items[-1]["E"]) < 2 and 5 < len(example) < 200 and not example.startswith(("Synonym", "Antonym")):
                        items[-1]["E"].append(example)
                elif line.startswith("#") and not line.startswith("##"):
                    definition = clean(line.lstrip("# "))
                    if len(definition) > 3 and not re.match(r"(ing|ed|or) ", definition) and "{{" not in definition and "}}" not in definition:
                        definition = re.sub(r"^\(ordinal \w+\) ", "", definition)
                        items.append({"D": definition, "E": [], "S": [], "A": [], "N": []})
            if pos in OPEN:
                plurals = [m[1] for i in items for m in [re.search(r'^Plural of "([^"]+)"', i["D"])] if m]
                if plurals:
                    yield word, plurals[0]
                items = [i for i in items if not FORM_OF.search(i["D"])]
            if items:
                parts.setdefault(pos, []).extend(items[:8])
        if parts:
            yield word, parts


# === Putting it together ===

def zipf(word):
    """How common a word is, from 0 to 8. For phrases it is only a guess from their words, and too high."""
    return max(0.0, wordfreq.zipf_frequency(word, "en") - 1.5 * fold(word).count(" "))


def daily_words(articles, rude, extra):
    chosen = []
    for word, parts in articles.items():
        if not re.fullmatch(r"[a-z]{5,12}", word) or word in rude or word in extra or not 2.3 <= zipf(word) <= 3.35:
            continue
        items = [i for p in parts.values() for i in p]
        if len(items) > 4 or not items[0]["E"] or not any(word[:5] in e.lower() for e in items[0]["E"]):
            continue
        if any(OFFENSIVE.search(" ".join([i["D"]] + i["E"] + i["S"])) for i in items):
            continue
        if re.search(r"(ness|ly|ing|ed|ism|ist|ity|able)$", word):
            continue
        chosen.append(word)
    skip = set(open(os.path.join(HERE, "not_word_of_the_day.txt"), encoding="utf-8").read().split())
    chosen = sorted(w for w in chosen if w not in skip)
    random.Random(4).shuffle(chosen)
    return chosen


def article_text(parts, bases):
    """Lines that start with their kind: F base form, P part of speech, D definition, E example, S synonyms, A antonyms, N similar."""
    lines = ["F" + b for b in bases]
    for pos, items in parts.items():
        lines.append("P" + pos)
        for i in items:
            lines.append("D" + i["D"])
            lines += ["E" + e for e in i["E"]]
            lines += [k + "|".join(i[k]) for k in "SAN" if i[k]]
    return "\n".join(lines)


def write_file(entries, daily):
    """All numbers are little-endian.
    Header: "TIDX", then 8 u32: version, words, word blocks, article blocks, daily words, and where the word blocks, articles and daily list start.
    Then a u32 for the start of every word block, counted from the first (and one more for the end), and for every article block its first word
    and its start (and one more pair for the end).
    Word block: 64 words: u8 letters shared with the word before, u8 further letters, those letters, u8 frequency (zipf x 25),
        u8 length of the word as it is written in UTF-8 (0 if it is the same), that word.
    Article block: raw deflate; the articles of the words from the first word on, each ending in a zero byte.
    Daily list: u32 numbers of words."""
    words, word_starts, previous = bytearray(), [], b""
    for i, (key, word, rank, _) in enumerate(entries):
        k = key.encode("ascii")
        if i % WORDS_PER_BLOCK == 0:
            word_starts.append(len(words))
            previous = b""
        shared = len(os.path.commonprefix([previous, k]))
        shown = b"" if word == key else word.encode("utf-8")
        words += bytes([shared, len(k) - shared]) + k[shared:] + bytes([rank, len(shown)]) + shown
        previous = k
    word_starts.append(len(words))

    articles, article_starts, block, first = bytearray(), [], bytearray(), 0
    def close(next_first):
        nonlocal block, first
        z = zlib.compressobj(9, zlib.DEFLATED, -15)
        article_starts.append((first, len(articles)))
        articles.extend(z.compress(bytes(block)) + z.flush())
        block, first = bytearray(), next_first
    for i, (_, _, _, text) in enumerate(entries):
        block += text.encode("utf-8") + b"\0"
        if len(block) >= ARTICLE_BLOCK:
            close(i + 1)
    if block:
        close(len(entries))
    article_starts.append((len(entries), len(articles)))

    number = {word: i for i, (_, word, _, _) in enumerate(entries)}
    index = struct.pack(f"<{len(word_starts)}I", *word_starts) + b"".join(struct.pack("<2I", *a) for a in article_starts)
    start = 36 + len(index)
    header = b"TIDX" + struct.pack("<8I", 1, len(entries), len(word_starts) - 1, len(article_starts) - 1, len(daily),
                                   start, start + len(words), start + len(words) + len(articles))
    with open(OUT, "wb") as f:
        f.write(header + index + words + articles + struct.pack(f"<{len(daily)}I", *(number[w] for w in daily)))
    print(f"{len(entries)} words, index {len(words)} bytes, articles {len(articles)} bytes in {len(article_starts) - 1} blocks, "
          f"{len(daily)} daily; file {os.path.getsize(OUT)} bytes")


def main(folder):
    words, synsets = read_wordnet(fetch(WORDNET, folder))
    articles, forms, rude = wordnet_articles(words, synsets)
    known = {w.lower() for w in articles}
    added = collections.Counter()
    extra = set()
    for word, parts in wiktionary_articles(fetch(WIKTIONARY, folder)):
        new = word.lower() not in known
        if isinstance(parts, str):
            if new and parts in articles and parts not in forms[word]:
                forms[word].append(parts)
            continue
        for pos, items in parts.items():
            # Function words always; others only when WordNet lacks a word that people really use.
            if pos in CLOSED or (new and zipf(word) >= 2.5):
                target = articles.setdefault(word, collections.OrderedDict())
                target[pos] = items
                # "come" is a verb before anything else.
                if pos in CLOSED - {"interjection", "expression"} and len(target.get("verb", [])) < 8:
                    target.move_to_end(pos, last=False)
                added[pos] += 1
                extra.add(word)
    print("from Wiktionary:", dict(added))
    for word, (pos, text) in OWN.items():
        old = articles.get(word)
        # What Wiktionary calls "verb" for a contraction says less.
        if old is None or pos == "contraction":
            articles[word] = {pos: [{"D": text, "E": [e for p in (old or {}).values() for i in p for e in i["E"]][:2], "S": [], "A": [], "N": []}]}
    for word, (pos, items) in BETTER.items():
        if pos == "conjunction" or pos == "adverb":
            for old in ("preposition", "interjection") if word in ("but", "not") else ():
                articles[word].pop(old, None)
        articles[word][pos] = [{"D": d, "E": [e], "S": [], "A": [], "N": []} for d, e in items]
        articles[word].move_to_end(pos, last=False)

    exact = set(articles)
    bases = {f: list(dict.fromkeys(b for b in bs if b != f)) for f, bs in forms.items()}
    # The app finds regular forms by itself.
    bases = {f: bs for f, bs in bases.items() if f in exact or not all(fold(b) in base_forms(fold(f)) for b in bs)}
    entries = []
    for word in exact | set(bases):
        key = fold(word)
        if not key or len(key.encode()) > 255:
            continue
        rank = 0 if word in rude else min(255, max(1, round(zipf(word) * 25)))
        entries.append((key, word, rank, article_text(articles.get(word, {}), [b for b in bases.get(word, []) if b in exact])))
    entries.sort(key=lambda e: (e[0], -e[2], e[1]))
    write_file(entries, daily_words(articles, rude, extra))
    return articles, entries


if __name__ == "__main__":
    main(sys.argv[1])
