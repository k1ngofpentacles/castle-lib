"""Castle Lib consumables (physiology part 2c1; design docs/design/castle-lib-physiology.md §9.3).

Writes data/castlelib/castlelib/consumables/*.json (rows read by physiology.consume.Consumables) and merges the alcohol
lines into en_us.json. Run from the module root: python -I tools/gen_consumables.py (gen_electrum.py, which rewrites
en_us.json whole, runs this afterwards). Never hand-edit the JSON.

A row is keyed by exactly one of item, tag, with an optional fluid: Forestry's drinks are fluids held in a container item
(forestry:can, forestry:wax_capsule, forestry:refractory_capsule; FluidContainerItem, drunk with finishUsingItem), so the
short mead row is the container item plus the fluid it must hold. Ids confirmed by the pack index (2026-12-02).
Fields: ethanol_g, blood_ml, infection_chance, stimulant, magic_kind, food, saturation, slow_onset (reserved, unused).
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources"))
M = "castlelib"
FOLDER = f"data/{M}/{M}/consumables"


def write(rel, obj):
    path = os.path.join(RES, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", newline="\n") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def merge(rel, update):
    path = os.path.join(RES, *rel.split("/"))
    data = {}
    if os.path.exists(path):
        with open(path) as f:
            data = json.load(f)
    data.update(update)
    write(rel, data)


FORESTRY_CONTAINERS = ["forestry:can", "forestry:wax_capsule", "forestry:refractory_capsule"]

# Short mead: one container drink. PROVISIONAL(physiology-consumption-short_mead): about 10 g ethanol (a weak mead,
# under one 14 g standard drink).
SHORT_MEAD_G = 10
SHORT_MEAD = [{"item": c, "fluid": "forestry:short_mead", "ethanol_g": SHORT_MEAD_G} for c in FORESTRY_CONTAINERS]

write(f"{FOLDER}/forestry.json", SHORT_MEAD)

merge(f"assets/{M}/lang/en_us.json", {
    # §9.3: a drink whose peak would pass 0.25 is refused
    "castlelib.physiology.retch": "Your stomach heaves; you cannot drink more.",
    # §9.3: vomiting on a fast rise past 0.15
    "castlelib.physiology.vomit": "You retch up what you drank.",
})
print("consumables generated: 1 file, %d rows" % len(SHORT_MEAD))
