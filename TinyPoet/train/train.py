"""Train the character model on data/train.txt; validate on data/heldout.txt.

python train.py NAME [--hours 3] [--d 192 --layers 6]   resumes from runs/NAME/last.pt if it exists
python train.py NAME --root ../../Ballads/train --init runs/v11/best.pt   another voice, started from this one's weights
Saves runs/NAME/last.pt every 500 steps and runs/NAME/best.pt at the lowest validation loss. Log in runs/NAME/log.txt.
"""
import argparse, math, os, time
import torch
import torch.nn.functional as F
from model import CharModel

HERE = os.path.dirname(os.path.abspath(__file__))


def load(root, part, stoi):
    text = open(os.path.join(root, "data", part + ".txt"), encoding="utf-8").read()
    return torch.tensor([stoi[c] for c in text if c in stoi], dtype=torch.long)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("name")
    ap.add_argument("--hours", type=float, default=3)
    ap.add_argument("--d", type=int, default=192)
    ap.add_argument("--layers", type=int, default=6)
    ap.add_argument("--heads", type=int, default=6)
    ap.add_argument("--context", type=int, default=256)
    ap.add_argument("--batch", type=int, default=64)
    ap.add_argument("--lr", type=float, default=1e-3)
    ap.add_argument("--dropout", type=float, default=0.1)
    ap.add_argument("--root", default=HERE)  # the folder holding data/ and runs/
    ap.add_argument("--init")  # a checkpoint to start from, with its characters
    a = ap.parse_args()
    out = os.path.join(a.root, "runs", a.name)
    os.makedirs(out, exist_ok=True)
    log = open(os.path.join(out, "log.txt"), "a", encoding="utf-8")
    dev = "cuda"

    init = torch.load(a.init, map_location=dev) if a.init else None
    chars = list(init["chars"]) if init else sorted(set(open(os.path.join(a.root, "data", "train.txt"), encoding="utf-8").read()))
    stoi = {c: i for i, c in enumerate(chars)}
    train, val = load(a.root, "train", stoi), load(a.root, "heldout", stoi)
    model = CharModel(len(chars), a.d, a.layers, a.heads, a.context, a.dropout).to(dev)
    if init:
        model.load_state_dict(init["model"])
    opt = torch.optim.AdamW(model.parameters(), lr=a.lr, betas=(0.9, 0.99), weight_decay=0.1)
    tokens_per_step = a.batch * a.context
    # The run's length in steps, from the measured speed of the first 50 steps; fixed after that so resuming keeps the schedule.
    step, total, best, spent = 0, None, 9e9, 0.0
    last = os.path.join(out, "last.pt")
    if os.path.exists(last):
        ck = torch.load(last, map_location=dev)
        model.load_state_dict(ck["model"]); opt.load_state_dict(ck["opt"])
        step, total, best, spent = ck["step"], ck["total"], ck["best"], ck["spent"]
        print("resumed at step", step, flush=True)
    params = sum(p.numel() for p in model.parameters())
    print(f"{params / 1e6:.2f}M parameters, {len(train) / 1e6:.1f}M train chars, {len(val) / 1e6:.2f}M heldout",
          file=log, flush=True)

    def save(path):
        torch.save(dict(model=model.state_dict(), opt=opt.state_dict(), step=step, total=total, best=best, spent=spent,
                        chars="".join(chars), config=model.config), path + ".part")
        os.replace(path + ".part", path)

    @torch.no_grad()
    def validate():
        model.eval()
        losses = []
        for i in range(0, len(val) - a.context - 1, a.context * 8):
            x = torch.stack([val[j:j + a.context] for j in range(i, min(i + a.context * 8, len(val) - a.context - 1), a.context)])
            y = torch.stack([val[j + 1:j + a.context + 1] for j in range(i, i + len(x) * a.context, a.context)])
            losses.append(F.cross_entropy(model(x.to(dev)).flatten(0, 1), y.to(dev).flatten()).item())
        model.train()
        return sum(losses) / len(losses)

    t0 = time.time()
    while total is None or step < total:
        if total is None and step == 50:
            per_step = (time.time() - t0) / 50
            total = int(a.hours * 3600 * 0.93 / per_step)  # 7% for validation and saving
            print(f"{per_step * 1000:.0f} ms a step, {total} steps, {total * tokens_per_step / len(train):.1f} epochs",
                  file=log, flush=True)
        warm, end = 300, total or 10 ** 9
        lr = a.lr * min(1, (step + 1) / warm) * (0.1 + 0.9 * 0.5 * (1 + math.cos(math.pi * min(1, step / end))))
        for g in opt.param_groups:
            g["lr"] = lr
        ix = torch.randint(len(train) - a.context - 1, (a.batch,))
        x = torch.stack([train[i:i + a.context] for i in ix]).to(dev)
        y = torch.stack([train[i + 1:i + a.context + 1] for i in ix]).to(dev)
        loss = F.cross_entropy(model(x).flatten(0, 1), y.flatten())
        opt.zero_grad(set_to_none=True)
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        opt.step()
        step += 1
        if step % 500 == 0 or step == total:
            spent += time.time() - t0
            t0 = time.time()
            v = validate()
            if v < best:
                best = v
                save(os.path.join(out, "best.pt"))
            save(last)
            print(f"step {step} train {loss.item():.3f} val {v:.3f} ({v / math.log(2):.3f} bits/char) lr {lr:.2e} "
                  f"{spent / 3600:.2f} h", file=log, flush=True)
    print("done", file=log, flush=True)


if __name__ == "__main__":
    main()
