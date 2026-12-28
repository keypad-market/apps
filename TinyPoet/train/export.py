"""Write a checkpoint as the app's model file, and test numbers for the Kotlin copy.

python export.py runs/NAME/best.pt
  ../app/src/main/assets/poet.bin    the model, matrices as int8 with a float scale per row
  ../app/src/test/resources/parity.txt  the prompt and the logits PyTorch gives for it with those same int8 weights

poet.bin, little-endian: "TPM1", int32 vocab, d, layers, heads, context, the vocab as ASCII, then the tensors in the order of
tensors(): a matrix is int32 rows, int32 columns, rows float32 scales, rows*columns int8; a vector is int32 n, n float32.
"""
import os, struct, sys
import numpy as np
import torch
from model import CharModel

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.join(HERE, "..", "app", "src")
PROMPT = "#THE SEA\nThe waves "


def tensors(m):
    yield m.tok.weight
    yield m.pos.weight
    for b in m.blocks:
        yield from (b.ln1.weight, b.ln1.bias, b.qkv.weight, b.proj.weight, b.ln2.weight, b.ln2.bias, b.up.weight, b.down.weight)
    yield from (m.ln.weight, m.ln.bias)


def quantize(w):
    scale = np.maximum(np.abs(w).max(axis=1), 1e-12) / 127
    q = np.clip(np.round(w / scale[:, None]), -127, 127).astype(np.int8)
    return q, scale.astype(np.float32)


def main(path, name="poet"):  # name: the voice, for NAME.bin and parity-NAME.txt
    ck = torch.load(path, map_location="cpu")
    cfg, chars = ck["config"], ck["chars"]
    m = CharModel(**cfg)
    m.load_state_dict(ck["model"])
    m.eval()
    os.makedirs(os.path.join(APP, "main", "assets"), exist_ok=True)
    with open(os.path.join(APP, "main", "assets", name + ".bin"), "wb") as f:
        f.write(b"TPM1" + struct.pack("<5i", cfg["vocab"], cfg["d"], cfg["layers"], cfg["heads"], cfg["context"]))
        f.write(chars.encode("ascii"))
        with torch.no_grad():
            for t in tensors(m):
                w = t.numpy().astype(np.float32)
                if w.ndim == 2:
                    q, s = quantize(w)
                    f.write(struct.pack("<2i", *w.shape) + s.tobytes() + q.tobytes())
                    t.copy_(torch.from_numpy(q.astype(np.float32) * s[:, None]))  # the reference uses what the app gets
                else:
                    f.write(struct.pack("<i", len(w)) + w.tobytes())
    stoi = {c: i for i, c in enumerate(chars)}
    with torch.no_grad():
        logits = m(torch.tensor([[stoi[c] for c in PROMPT]]))[0]
    os.makedirs(os.path.join(APP, "test", "resources"), exist_ok=True)
    with open(os.path.join(APP, "test", "resources", "parity-" + name + ".txt"), "w", encoding="ascii", newline="\n") as f:
        f.write(PROMPT.replace("\n", "\\n") + "\n")
        for row in logits.numpy():
            f.write(" ".join(f"{v:.6f}" for v in row) + "\n")
    print("wrote", os.path.getsize(os.path.join(APP, "main", "assets", name + ".bin")), "bytes")


if __name__ == "__main__":
    main(*sys.argv[1:3])
