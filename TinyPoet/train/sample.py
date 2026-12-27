"""Write poems with a checkpoint (or the Markov chain) and check them for copied runs of 8 words.

python sample.py runs/NAME/best.pt [--n 50] [--temp 0.8] [--out file]
python sample.py markov:7 ...        the Markov chain of that order instead
"""
import argparse, os, random, re
from collections import defaultdict
import torch
from model import CharModel

HERE = os.path.dirname(os.path.abspath(__file__))
THEMES = ["THE SEA", "NIGHT", "LOVE", "SPRING", "AUTUMN", "THE MOON", "WINTER", "HOME", "DREAMS", "THE ROSE", "STARS",
          "MORNING", "THE RIVER", "FRIENDSHIP", "THE GARDEN", "RAIN", "MEMORY", "THE WIND", "SUMMER", "BIRDS"]
RUN = 8


def words(text):
    return re.findall(r"[a-z']+", text.lower())


def copy_index(train_text):
    """Every run of 8 words in the training poems, with how many poems have it."""
    poems = defaultdict(set)
    for n, poem in enumerate(train_text.split("\n#")):
        w = words(poem)
        for i in range(len(w) - RUN + 1):
            seen = poems[hash(tuple(w[i:i + RUN]))]
            if len(seen) < 3:  # 3 is enough to call it common
                seen.add(n)
    return {k: len(v) for k, v in poems.items()}


def copied(poem, index):
    """Runs of 8 words that are in the training text, leaving out common ones (in 3 or more poems)."""
    w = words(poem)
    return [" ".join(w[i:i + RUN]) for i in range(len(w) - RUN + 1) if index.get(hash(tuple(w[i:i + RUN])), 3) < 3]


@torch.no_grad()
def write(model, chars, prompt, temp, top_k=20, limit=900, rng=None):  # the app's TOP, LONGEST and LONG
    stoi = {c: i for i, c in enumerate(chars)}
    ctx = model.config["context"]
    ids = [stoi[c] for c in prompt]
    out, start = prompt, 0
    for _ in range(limit):
        if len(ids) - start > ctx:  # as the app does: a full context starts again from its last quarter
            start = len(ids) - ctx // 4
        logits = model(torch.tensor([ids[start:]]))[0, -1] / temp
        if len(out) - len(prompt) < 80:
            logits[stoi["#"]] = -1e9  # no poem ends before 80 letters
        v, i = torch.topk(logits, top_k)
        ch = chars[i[torch.multinomial(torch.softmax(v, 0), 1, generator=rng)].item()]
        if ch == "#":
            break
        out += ch
        ids.append(stoi[ch])
        if len(out) - len(prompt) > 450 and out.endswith("\n\n"):
            break
    return out.rstrip()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("model")
    ap.add_argument("--n", type=int, default=50)
    ap.add_argument("--temp", type=float, default=0.8)
    ap.add_argument("--out")
    a = ap.parse_args()
    train = open(os.path.join(HERE, "data", "train.txt"), encoding="utf-8").read()
    rng = random.Random(1)
    if a.model.startswith("markov:"):
        from markov import Markov
        mk = Markov(train, int(a.model.split(":")[1]))
        make = lambda p: mk.sample(p, 600, a.temp, rng).rstrip()
    else:
        ck = torch.load(a.model, map_location="cpu")
        m = CharModel(**ck["config"]); m.load_state_dict(ck["model"]); m.eval()
        g = torch.Generator().manual_seed(1)
        make = lambda p: write(m, ck["chars"], p, a.temp, rng=g)
    index = copy_index(train)
    poems, bad = [], 0
    for n in range(a.n):
        p = make("#" + THEMES[n % len(THEMES)] + "\n")
        c = copied(p, index)
        bad += bool(c)
        poems.append(p + ("\n[copied: " + " | ".join(c) + "]" if c else ""))
    text = "\n\n----\n\n".join(poems) + f"\n\n{bad} of {a.n} poems copy a run of {RUN} words\n"
    if a.out:
        open(a.out, "w", encoding="utf-8").write(text)
    print(text)


if __name__ == "__main__":
    main()
