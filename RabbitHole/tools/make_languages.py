"""Writes assets/languages.txt: every open Wikipedia with at least 50,000 articles, in the order of their English names, English on top.
A line: code, English name, own name, "rtl" or "ltr"."""
import json, os, urllib.request

def get(url):
    ask = urllib.request.Request(url, headers={"User-Agent": "RabbitHole/1.0 (https://github.com/keypad-market/apps)"})
    return json.load(urllib.request.urlopen(ask, timeout=60))

matrix = get("https://meta.wikimedia.org/w/api.php?action=sitematrix&smtype=language&smlangprop=code|name|localname|dir|site"
             "&smsiteprop=code|url&format=json&formatversion=2")["sitematrix"]
table = json.loads(get("https://commons.wikimedia.org/w/api.php?action=query&prop=revisions&rvprop=content&rvslots=main&format=json&formatversion=2"
            "&titles=Data:Wikipedia_statistics/data.tab")["query"]["pages"][0]["revisions"][0]["slots"]["main"]["content"])
names = [f["name"] for f in table["schema"]["fields"]]
rows = [dict(zip(names, r)) for r in table["data"]]
count = {r["site"].split(".")[0]: r["articles"] for r in rows if r["site"].endswith(".wikipedia")}
found = []
for key, language in matrix.items():
    if not key.isdigit():
        continue
    for site in language["site"]:
        if site["code"] != "wiki" or site.get("closed"):
            continue
        code = site["url"].split("//")[1].split(".")[0]
        if count.get(code, 0) >= 50000 or code == "simple":
            found.append((code != "en", -count.get(code, 0), code, language["localname"], language["name"], language["dir"]))
found.append((True, -count["simple"], "simple", "Simple English", "Simple English", "ltr"))
seen = set()
with open(os.path.join(os.path.dirname(__file__), "../app/src/main/assets/languages.txt"), "w", encoding="utf-8", newline="\n") as out:
    for *_, code, english, own, way in sorted(found, key=lambda f: (f[2] != 'en', f[2] != 'simple', f[3])):
        if code not in seen:
            seen.add(code)
            out.write(f"{code}\t{english}\t{own}\t{way}\n")
print(len(seen))
