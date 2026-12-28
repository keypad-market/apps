"""Download the public domain epics, tragedies and dialogues The Portable Homer learns from, from Gutenberg's mirror.

python get_texts.py          write ../docs/sources.csv
python get_texts.py --get    also download what is missing into data/raw (2 seconds apart)

Prose translations first; verse only where no prose one is free (Quintus, Beowulf, the Kalevala, Sophocles).
Every translator died by 1955, as for Tiny Poet. Left out: the King James Bible (Crown patent in the UK), Gilbert Murray (died 1957), the Edda (Bellows is mostly scholarly notes),
Gilgamesh (only scholarly fragments with cuneiform notes are on Gutenberg).
"""
import csv, os, sys, time

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "TinyPoet", "train"))
from get_books import fetch  # noqa: E402  the same mirror and fallbacks

HERE = os.path.dirname(os.path.abspath(__file__))
RAW = os.path.join(HERE, "data", "raw")
SOURCES = os.path.join(HERE, "..", "docs", "sources.csv")

# number, the title the model sees, translator (died), how many letters at most (0: all), so no one book swamps Homer
BOOKS = [
    (2199, "THE ILIAD", "Samuel Butler (1902)", 0),
    (3059, "THE ILIAD", "Andrew Lang, Walter Leaf, Ernest Myers (1927)", 0),
    (22382, "THE ILIAD", "Theodore Alois Buckley (1856)", 0),
    (74231, "THE ILIAD", "Alfred John Church, retold (1912)", 0),
    (1727, "THE ODYSSEY", "Samuel Butler (1902)", 0),
    (1728, "THE ODYSSEY", "S. H. Butcher, Andrew Lang (1912)", 0),
    (6370, "THE ODYSSEY", "Alfred John Church, retold (1912)", 0),
    (348, "HESIOD AND THE HYMNS", "Hugh G. Evelyn-White (1924)", 0),
    (830, "THE ARGONAUTS", "R. C. Seaton (1915)", 0),
    (658, "THE FALL OF TROY", "Arthur S. Way (1930), verse", 0),
    (73488, "THE AENEID", "John Conington (1869)", 0),
    (15081, "A TRAGEDY", "Theodore Alois Buckley (1856), Euripides", 0),
    (27458, "A TRAGEDY", "Theodore Alois Buckley (1856), Aeschylus", 0),
    (31, "A TRAGEDY", "Francis Storr (1919), Sophocles, verse", 0),
    (1497, "A DIALOGUE", "Benjamin Jowett (1893), Plato, The Republic", 1_500_000),
    (1658, "A DIALOGUE", "Benjamin Jowett (1893), Plato, Phaedo", 0),
    (1656, "A DIALOGUE", "Benjamin Jowett (1893), Plato, Apology", 0),
    (1657, "A DIALOGUE", "Benjamin Jowett (1893), Plato, Crito", 0),
    (1600, "A DIALOGUE", "Benjamin Jowett (1893), Plato, Symposium", 0),
    (1636, "A DIALOGUE", "Benjamin Jowett (1893), Plato, Phaedrus", 0),
    (1672, "A DIALOGUE", "Benjamin Jowett (1893), Plato, Gorgias", 0),
    (1643, "A DIALOGUE", "Benjamin Jowett (1893), Plato, Meno", 0),
    (79976, "OSSIAN", "James Macpherson (1796)", 0),
    (1152, "THE VOLSUNGS", "Eirikr Magnusson (1913), William Morris (1896)", 0),
    (981, "BEOWULF", "Francis Barton Gummere (1919), verse", 0),
    (5186, "THE KALEVALA", "John Martin Crawford (1916), verse", 600_000),
    (15474, "THE MAHABHARATA", "Kisari Mohan Ganguli (1908)", 1_500_000),
    (15475, "THE MAHABHARATA", "Kisari Mohan Ganguli (1908)", 1_500_000),
]


def download():
    os.makedirs(RAW, exist_ok=True)
    for number, title, _, _ in BOOKS:
        path = os.path.join(RAW, f"{number}.txt")
        if os.path.exists(path):
            continue
        try:
            data = fetch(str(number))
            with open(path + ".part", "wb") as f:
                f.write(data)
            os.replace(path + ".part", path)
            print("got", number, title, len(data) // 1000, "kB", flush=True)
        except OSError as e:
            print("FAILED", number, title, e, flush=True)
        time.sleep(2)


if __name__ == "__main__":
    os.makedirs(os.path.dirname(SOURCES), exist_ok=True)
    with open(SOURCES, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f)
        w.writerow(["number", "shown as", "translator (died)", "letters at most", "link"])
        w.writerows((n, t, tr, cap or "all", f"https://www.gutenberg.org/ebooks/{n}") for n, t, tr, cap in BOOKS)
    print(len(BOOKS), "books")
    if "--get" in sys.argv:
        download()
