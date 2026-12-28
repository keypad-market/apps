"""Themed ballads for the Ballads voice, written by an Apache 2.0 Qwen3 model with vLLM on a rented GPU, then appended to
data/train.txt (books only kept as data/train-books.txt). heldout.txt stays real ballads only.

python teacher.py          write data/teacher.jsonl and merge it
python teacher.py prompts  print a few prompts, without a GPU
"""
import json, os, random, sys

HERE = os.path.dirname(os.path.abspath(__file__))
THEMES = ["TRUE LOVE", "THE SEA", "THE OUTLAW", "THE BATTLE", "THE KING", "THE FAIR MAID", "THE GHOST", "THE SOLDIER", "THE SAILOR",
          "THE HIGHWAYMAN", "THE WEDDING", "THE FAREWELL", "THE HUNT", "THE COWBOY", "THE MINER", "THE ELF QUEEN", "THE MURDER",
          "THE HARVEST", "THE WINTER NIGHT", "THE JOURNEY HOME"]
DETAILS = ["a letter", "a ring", "a grey horse", "a ford in flood", "an old inn", "a castle gate", "a greenwood", "a ship that is late",
           "a jealous sister", "a hanging at dawn", "a promise of seven years", "a purse of gold", "a lonely moor", "a mother's warning",
           "a disguise", "a duel", "a lost child", "a fair on market day", "a silver horn", "a broken token"]
BALLAD = ("Write a traditional ballad about {theme}, involving {detail}, in the style of old English and Scottish folk ballads: "
          "four-line stanzas, simple strong rhyme, plain old words, speech between the characters, some repetition. "
          "Six to eight stanzas. Only the ballad: no title, no stanza numbers, no notes.")


def prompts(n=1600):
    rng = random.Random(3)
    return [(t, BALLAD.format(theme=t.lower(), detail=rng.choice(DETAILS))) for t in (THEMES[i % len(THEMES)] for i in range(n))]


def main(model="Qwen/Qwen3-14B"):
    from vllm import LLM, SamplingParams
    sys.path.insert(0, os.path.join(HERE, "..", "..", "PortableHomer", "train"))
    from merge import merge
    llm = LLM(model, max_model_len=4096, gpu_memory_utilization=0.92)
    todo = prompts()
    outs = llm.chat([[{"role": "user", "content": p}] for _, p in todo],
                    SamplingParams(temperature=0.9, top_p=0.95, max_tokens=500, repetition_penalty=1.05, seed=1),
                    chat_template_kwargs={"enable_thinking": False})
    path = os.path.join(HERE, "data", "teacher.jsonl")
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        for (title, _), o in zip(todo, outs):
            if o.outputs[0].finish_reason == "stop":
                f.write(json.dumps({"title": title, "text": o.outputs[0].text.strip()}) + "\n")
    merge(path, HERE)


if __name__ == "__main__":
    if sys.argv[1:] == ["prompts"]:
        print(*prompts()[:3], sep="\n")
        assert len({t for t, _ in prompts()}) == len(THEMES)
    else:
        main()
