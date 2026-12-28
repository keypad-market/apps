"""Themed passages for The Portable Homer and themed poems for Tiny Poet 1.1, written by an Apache 2.0 Qwen3 model with vLLM on a
rented GPU. Writes data/teacher_homer.jsonl and data/teacher_poems.jsonl ({"title", "text"}).

python teacher.py [MODEL]     default Qwen/Qwen3-14B (48 GB card); Qwen/Qwen3-30B-A3B-Instruct-2507 needs 80 GB
python teacher.py prompts     print a few prompts, without a GPU
"""
import json, os, random, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
THEMES = ["THE SEA", "BATTLE", "THE GODS", "HOMECOMING", "WRATH", "GRIEF", "A FEAST", "A JOURNEY", "FATE", "NIGHT", "THE UNDERWORLD",
          "THE HERO", "THE CITY", "FRIENDSHIP", "THE KING", "LOVE", "DEATH", "THE STORM", "JUSTICE", "WISDOM"]
FORMS = ["a passage of epic narrative", "a speech by a captain to his men before a battle", "a lament", "a prayer to a god and its answer",
         "a passage from an ancient dialogue between a philosopher and a young friend", "a tragic chorus, written as prose",
         "a passage in the manner of the Epic of Gilgamesh, with its repetitions", "a tale an old man tells at a feast",
         "a description full of long Homeric similes", "a quarrel between two heroes"]
DETAILS = ["an island", "a mountain pass", "a walled city", "a river at dawn", "a hall with a great fire", "a broken ship", "an old oracle",
           "a mother waiting", "a bronze shield", "a sacrifice", "a long siege", "a stranger at the door", "a harvest", "a winter camp",
           "a garden of the dead", "a king who cannot sleep", "a lost companion", "a gift that brings ruin", "a narrow strait", "a shepherd"]
HOMER = ("Write {form} about {theme}, involving {detail}. Use the grave, rolling English of nineteenth-century prose translations of Homer "
         "and Plato: epithets, similes, formal speeches. About 200 words, in two to four paragraphs. No title, no heading, no notes.")
MOTIFS = ["a single image", "a memory", "an address to someone", "a question", "a change of season", "a walk", "a parting", "a morning"]
POEMS = ("Write a short poem about {theme} built on {detail}, in the style of English lyric poetry written before 1900: rhyme, regular "
         "metre, plain old words. Two or three stanzas. Only the poem: no title, no notes.")


def homer_prompts(n=3500):
    rng = random.Random(1)
    return [(t, HOMER.format(form=rng.choice(FORMS), theme=t.lower(), detail=rng.choice(DETAILS)))
            for t in (THEMES[i % len(THEMES)] for i in range(n))]


def poem_prompts(n=5000):
    sys.path.insert(0, HERE)
    themes = ["THE SEA", "NIGHT", "LOVE", "SPRING", "AUTUMN", "THE MOON", "WINTER", "HOME", "DREAMS", "THE ROSE", "STARS",
              "MORNING", "THE RIVER", "FRIENDSHIP", "THE GARDEN", "RAIN", "MEMORY", "THE WIND", "SUMMER", "BIRDS"]  # Tiny Poet's
    rng = random.Random(2)
    return [(t, POEMS.format(theme=t.lower(), detail=rng.choice(MOTIFS + DETAILS))) for t in (themes[i % len(themes)] for i in range(n))]


def main(model="Qwen/Qwen3-14B"):
    from vllm import LLM, SamplingParams
    llm = LLM(model, max_model_len=4096, gpu_memory_utilization=0.92)
    for name, prompts, tokens in (("teacher_homer", homer_prompts(), 450), ("teacher_poems", poem_prompts(), 300)):
        t0 = time.time()
        outs = llm.chat([[{"role": "user", "content": p}] for _, p in prompts],
                        SamplingParams(temperature=0.9, top_p=0.95, max_tokens=tokens, repetition_penalty=1.05, seed=1),
                        chat_template_kwargs={"enable_thinking": False})
        kept = 0
        with open(os.path.join(HERE, "data", name + ".jsonl"), "w", encoding="utf-8", newline="\n") as f:
            for (title, _), o in zip(prompts, outs):
                if o.outputs[0].finish_reason == "stop":
                    f.write(json.dumps({"title": title, "text": o.outputs[0].text.strip()}) + "\n")
                    kept += 1
        print(f"{name}: {kept} of {len(prompts)} in {time.time() - t0:.0f} s", flush=True)


if __name__ == "__main__":
    if sys.argv[1:] == ["prompts"]:
        for p in (homer_prompts()[:3] + poem_prompts()[:2]):
            print(p)
        assert len({p for _, p in homer_prompts()}) > 1500
    else:
        main(*sys.argv[1:2])
