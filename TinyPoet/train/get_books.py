"""Choose public domain poetry books from Gutenberg's catalog and download them from its mirror.

python get_books.py          list the choice and write ../docs/sources.csv
python get_books.py --get    also download what is missing into data/raw (2 seconds apart)
"""
import csv, os, re, sys, time, urllib.error, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
CATALOG = os.path.join(HERE, "data", "catalog", "pg_catalog.csv")
RAW = os.path.join(HERE, "data", "raw")
SOURCES = os.path.join(HERE, "..", "docs", "sources.csv")
MIRROR = "https://gutenberg.pglaf.org/cache/epub/{0}/pg{0}.txt"
OLD_LAYOUT = "https://gutenberg.pglaf.org/{1}/{0}/{0}{2}.txt"  # some books are only in the mirror's old folders
LAST_DEATH = 1955  # in the public domain in the USA and where copyright lasts 70 years after death

# Mostly short, lyrical poems from about 1790 to 1930, so that the model learns one kind of English.
POETS = """Dickinson, Emily|Teasdale, Sara|Wordsworth, William|Keats, John|Shelley, Percy|Blake, William
Rossetti, Christina|Rossetti, Dante|Tennyson, Alfred|Byron, George|Poe, Edgar|Longfellow, Henry|Housman, A. E|Yeats, W. B
Hardy, Thomas|Stevenson, Robert Louis|Millay, Edna|Whittier, John|Bryant, William Cullen|Emerson, Ralph|Brontë, |Bronte,
Browning, Elizabeth|Arnold, Matthew|Clough, Arthur|Hopkins, Gerard|Meynell, Alice|Thompson, Francis|Swinburne, Algernon
Morris, William|Carman, Bliss|Lampman, Archibald|Scott, Duncan|Roberts, Charles G|Crane, Stephen|Whitman, Walt|Dunbar, Paul
Drinkwater, John|Brooke, Rupert|Owen, Wilfred|Thomas, Edward|Davies, W. H|Bridges, Robert|Dowson, Ernest|Wilde, Oscar
Symons, Arthur|Lowell, Amy|Lowell, James|Wylie, Elinor|Reese, Lizette|Guiney, Louise|Lawrence, D. H|Naidu, Sarojini
Dutt, Toru|Clare, John|Hood, Thomas|Moore, Thomas|Landor, Walter|Robinson, Edwin|Wilcox, Ella|Cawein, Madison
Coleridge, Samuel|Coleridge, Mary|Patmore, Coventry|MacDonald, George|Lanier, Sidney|Johnson, James Weldon|Moody, William
Russell, George William|Tynan, Katharine|Holmes, Oliver|Van Dyke, Henry|Le Gallienne, Richard|Nesbit, E|Thaxter, Celia
Aldrich, Thomas|Jackson, Helen|Field, Eugene|Hemans, |Barnes, William|Henley, William|Watson, William|Seeger, Alan
Kilmer, Joyce|Shakespeare, William|Donne, John|Herbert, George|Marvell, Andrew|Vaughan, Henry|McKay, Claude|Johnson, E. Pauline
Tagore, Rabindranath|Sherman, Francis|Sherman, Frank|Trowbridge, John|Lang, Andrew|Santayana, George|Scollard, Clinton
Cone, Helen|Harper, Frances|Monroe, Harriet|Mew, Charlotte|Ledwidge, Francis|Rice, Cale|Pickthall, Marjorie|Tabb, John
Herrick, Robert|Cowper, William|Gray, Thomas|Lazarus, Emma|Bates, Katharine|Stoddard, |Taylor, Bayard|Chesterton, G. K"""
POETS = tuple(p.strip() for p in POETS.replace("\n", "|").split("|"))

NOT_POEMS = re.compile(
    r"\b(letters?|life|essays?|prose|plays?|drama|tragedy|biograph\w*|lectures?|journals?|stories|tales? of|novel|"
    r"translat\w*|homer|iliad|odyssey|aeneid|virgil|faust|dante|beowulf|criticism|notes on|study|introduction|index|"
    r"concordance|dialect|esperanto|autocrat|professor|prelude to|table)\b", re.I)

# Parts of a complete edition that is also in the list, mostly prose or notes, comic dialect, or book-length epics
SKIP = {str(n) for n in (*range(7388, 7400), *range(9560, 9587), 616, 1062, 1393, 8187, 12696, 17630, 20404, 21628, 21700,
                         21941, 23597, 29795, 31926, 36150, 40442, 45484, 53747, 55749, 56621, 56712, 60505, 66213, 67336, 1545)}


# Added for 1.1 although the rules below miss them: the Oxford Book of Ballads (Quiller-Couch, died 1944) and Tagore's own English
EXTRA = {"44593", "7164", "6522", "6686"}


def choose():
    chosen, seen = [], set()
    with open(CATALOG, encoding="utf-8") as f:
        for r in csv.DictReader(f):
            authors = r["Authors"].split(";")
            death = re.search(r"-(\d{4})", authors[0])
            title = " ".join(r["Title"].split())
            if r["Text#"] in EXTRA:
                chosen.append((r["Text#"], title, authors[0].strip()))
                continue
            if (r["Text#"] in SKIP or r["Type"] != "Text" or r["Language"] != "en" or not r["Authors"].startswith(POETS)
                    or re.search(r"\[(Translator|Editor|Compiler)\]", r["Authors"])
                    or not death or int(death.group(1)) > LAST_DEATH
                    or not re.search(r"\b(poetry|poems|sonnets|verse)\b", r["Subjects"] + " " + title, re.I)
                    or re.search(r"translations into|criticism|drama|fiction|correspondence", r["Subjects"], re.I)
                    or NOT_POEMS.search(title)):
                continue
            key = (authors[0], re.sub(r"\W+", "", title.lower()))
            if key not in seen:
                seen.add(key)
                chosen.append((r["Text#"], title, authors[0].strip()))
    return chosen


def fetch(number):
    folders = "/".join(number[:-1]) if len(number) > 1 else "0"
    urls = [MIRROR.format(number)] + [OLD_LAYOUT.format(number, folders, end) for end in ("-0", "")]
    for i, url in enumerate(urls):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "small-poetry-corpus/1.0"})
            with urllib.request.urlopen(request, timeout=60) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code != 404 or i == len(urls) - 1:
                raise
            time.sleep(2)


def download(books):
    os.makedirs(RAW, exist_ok=True)
    failed = 0
    for n, (number, title, _) in enumerate(books, 1):
        path = os.path.join(RAW, number + ".txt")
        if os.path.exists(path):
            continue
        try:
            data = fetch(number)
            with open(path + ".part", "wb") as f:
                f.write(data)
            os.replace(path + ".part", path)
            failed = 0
        except OSError as e:
            print("FAILED", number, title, e, flush=True)
            failed += 1
            if failed >= 5:
                sys.exit("Five failures in a row, stopping so the mirror isn't bothered.")
        if n % 25 == 0:
            print(n, "of", len(books), flush=True)
        time.sleep(2)


if __name__ == "__main__":
    books = choose()
    os.makedirs(os.path.dirname(SOURCES), exist_ok=True)
    with open(SOURCES, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f)
        w.writerow(["number", "title", "author", "link"])
        w.writerows((*b, "https://www.gutenberg.org/ebooks/" + b[0]) for b in books)
    print(len(books), "books")
    if "--get" in sys.argv:
        download(books)
        files = [f for f in os.listdir(RAW) if f.endswith(".txt")]
        print(len(files), "files,", sum(os.path.getsize(os.path.join(RAW, f)) for f in files) // 10**6, "MB")
