"""Writes app/src/main/assets/languages.txt from Mozilla's list of models. Run it again to add new or better models:
python tools/make_languages.py

Lines: "L code name", then the files of both directions: "to" is from English, "from" is into English.
"F to|from kind path packed unpacked md5", separated by tabs. The sizes are in bytes, md5 is of the packed file, in base64."""
import concurrent.futures, json, os, struct, urllib.parse, urllib.request

BUCKET = "moz-fx-translations-data--303e-prod-translations-data"
FILES = f"https://storage.googleapis.com/{BUCKET}/"
NAMES = dict(af="Afrikaans", ar="Arabic", az="Azerbaijani", be="Belarusian", bg="Bulgarian", bn="Bengali", bs="Bosnian", ca="Catalan",
    cs="Czech", da="Danish", de="German", el="Greek", es="Spanish", et="Estonian", eu="Basque", fa="Persian", fi="Finnish", fr="French",
    gl="Galician", gu="Gujarati", he="Hebrew", hi="Hindi", hr="Croatian", hu="Hungarian", id="Indonesian", it="Italian", ja="Japanese",
    kn="Kannada", ko="Korean", lt="Lithuanian", lv="Latvian", ml="Malayalam", mr="Marathi", ms="Malay", nb="Norwegian", nl="Dutch",
    pl="Polish", pt="Portuguese", ro="Romanian", ru="Russian", sk="Slovak", sl="Slovenian", sq="Albanian", sr="Serbian", sv="Swedish",
    ta="Tamil", te="Telugu", th="Thai", tl="Tagalog", tr="Turkish", ug="Uyghur", uk="Ukrainian", ur="Urdu", vi="Vietnamese",
    zh="Chinese (simplified)", zh_hant="Chinese (traditional)", **{"is": "Icelandic"})
KINDS = dict(model="model", lexicalShortlist="lex", vocab="vocab", srcVocab="vocab", trgVocab="target")
SAME = dict(hr="hbs", sr="hbs", bs="hbs")  # one model reads all three

def get(url, **headers):
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=60) as r:
        return r.read()

models = json.loads(get(FILES + "db/models.json"))["models"]
def released(pair):
    return next((m for m in models.get(pair, []) if (m["releaseStatus"] or "").startswith("Release")), None)

def file(job):
    code, way, kind, path = job
    info = json.loads(get(f"https://storage.googleapis.com/storage/v1/b/{BUCKET}/o/{urllib.parse.quote(path, safe='')}"))
    size = int(info["size"])
    unpacked = struct.unpack("<I", get(FILES + path, Range=f"bytes={size - 4}-{size - 1}"))[0]  # gzip ends with it
    return "\t".join(["F", way, KINDS[kind], path, str(size), str(unpacked), info["md5Hash"]])

jobs, skipped = [], [k for k in models if k.split("-")[0] != "en" and k.split("-")[0] not in NAMES]
for code in NAMES:
    to, back = released("en-" + code), released(code + "-en") or (released(SAME[code] + "-en") if code in SAME else None)
    if not to or not back:
        skipped.append(code)
        continue
    jobs += [(code, way, kind, f["path"]) for way, m in (("to", to), ("from", back)) for kind, f in m["files"].items()]
with concurrent.futures.ThreadPoolExecutor(12) as pool:
    lines = list(pool.map(file, jobs))
out, last = [], None
for (code, *_), line in sorted(zip(jobs, lines), key=lambda x: NAMES[x[0][0]]):
    if code != last: out.append(f"L\t{code}\t{NAMES[code]}")
    last = code
    out.append(line)
to = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/assets/languages.txt")
with open(to, "w", encoding="utf8", newline="\n") as f: f.write("\n".join(out) + "\n")
print(sum(x[0] == "L" for x in out), "languages; left out:", skipped)
