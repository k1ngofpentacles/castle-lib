"""sounds.json and the subtitle lang lines for Castle Lib's sound events (lq-406e part 3). Run from the module root:
python -I tools/gen_sounds.py (gen_electrum.py runs it too, after it rewrites en_us.json whole). Never hand-edit the JSON.
The sound files come from their own generators (gen_perfect_block_sound.py, plain `python`)."""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources"))
M = "castlelib"

# event id -> (ogg under assets/castlelib/sounds/, subtitle text). PROVISIONAL(perfect-block-sparks)
SOUNDS = {
    "combat.perfect_block": ("combat/perfect_block", "Shield rings"),
}

sounds = {}
subs = {}
for event, (path, text) in SOUNDS.items():
    sounds[event] = {"sounds": [f"{M}:{path}"], "subtitle": f"subtitles.{M}.{event}"}
    subs[f"subtitles.{M}.{event}"] = text

with open(os.path.join(RES, "assets", M, "sounds.json"), "w", newline="\n") as f:
    json.dump(sounds, f, indent=2)
    f.write("\n")

lang = os.path.join(RES, "assets", M, "lang", "en_us.json")
with open(lang, encoding="utf-8") as f:
    data = json.load(f)
data.update(subs)
with open(lang, "w", encoding="utf-8", newline="\n") as f:
    json.dump(data, f, indent=2, ensure_ascii=False)
    f.write("\n")
print("sounds generated:", ", ".join(SOUNDS))
