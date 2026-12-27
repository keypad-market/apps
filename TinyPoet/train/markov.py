"""Character Markov chain with Witten-Bell interpolation, on the same text as the transformer.

python markov.py            bits per character on data/heldout.txt for several orders
"""
import math, os, random
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))


class Markov:
    def __init__(self, text, order):
        self.order, self.vocab = order, sorted(set(text))
        self.count = [Counter(text[i:i + n] for i in range(len(text) - n + 1)) for n in range(order + 1)]
        self.total, self.types = defaultdict(int), defaultdict(int)  # per context: count and distinct next characters
        for n in range(1, order + 1):
            for gram, c in self.count[n].items():
                self.total[gram[:-1]] += c
                self.types[gram[:-1]] += 1

    def prob(self, context, ch):
        p = 1 / len(self.vocab)
        for n in range(0, self.order):
            if n > len(context):
                break
            h = context[len(context) - n:] if n else ""
            t = self.total.get(h, 0)
            if t:
                u = self.types[h]
                p = (self.count[n + 1].get(h + ch, 0) + u * p) / (t + u)
        return p

    def sample(self, prompt, length, temperature=1.0, rng=random):
        out = prompt
        for _ in range(length):
            ctx = out[-(self.order - 1):]
            w = [self.prob(ctx, c) ** (1 / temperature) for c in self.vocab]
            ch = rng.choices(self.vocab, w)[0]
            if ch == "#":  # the next poem begins
                break
            out += ch
        return out


def bits_per_char(model, text):
    k = model.order - 1
    return -sum(math.log2(model.prob(text[max(0, i - k):i], text[i])) for i in range(1, len(text))) / (len(text) - 1)


if __name__ == "__main__":
    train = open(os.path.join(HERE, "data", "train.txt"), encoding="utf-8").read()
    held = open(os.path.join(HERE, "data", "heldout.txt"), encoding="utf-8").read()[:100000]
    for order in (4, 6, 8, 10):
        m = Markov(train, order)
        print(f"order {order} (context {order - 1} characters): {bits_per_char(m, held):.3f} bits per character", flush=True)
