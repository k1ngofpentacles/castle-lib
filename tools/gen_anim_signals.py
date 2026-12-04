"""Castle Lib animation signals (animation batch 0 part C, build note section 3). Run from the module root:
python -I tools/gen_anim_signals.py. Never hand-edit the JSON.

Writes the twelve signals Castle Lib ships to src/main/resources/data/castlelib/castlelib/anim_signals/<name>.json:
{"tell": bool, "hold": bool, "cancels": [layer...], "max_ticks": int}. A tell clips goes on the tell layer and cancels the
gesture layer; a hold stays on the entity and is re-sent to a late joiner. max_ticks 200 is a GUESS (lane call), said in each
file's _note. Signal indices are the ids sorted, built at load, never written here.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources", "data", "castlelib", "castlelib", "anim_signals"))

TELLS = {"stagger", "hitstun", "perfect_block", "guard_broken", "dodge", "perfect_dodge", "fizzle", "cast_telegraph"}
HOLDS = {"stagger", "braced", "guard_broken"}
NAMES = ["strike", "hitstun", "braced", "stagger", "stagger_end", "block_hit", "perfect_block", "guard_broken", "dodge",
         "perfect_dodge", "fizzle", "cast_telegraph"]
NOTES = {
    "strike": "registered, never sent in batch 0: its timing is the wind-up mechanic (lq-344)",
}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name in NAMES:
        note = "max_ticks 200 is a GUESS (lane call, batch 0 part C)"
        if name in NOTES:
            note = NOTES[name] + "; " + note
        obj = {
            "_note": note,
            "tell": name in TELLS,
            "hold": name in HOLDS,
            "cancels": ["gesture"] if name in TELLS else [],
            "max_ticks": 200,
        }
        with open(os.path.join(OUT, name + ".json"), "w", newline="\n") as f:
            json.dump(obj, f, indent=2)
            f.write("\n")
    print("wrote", len(NAMES), "signals to", OUT)


if __name__ == "__main__":
    main()
