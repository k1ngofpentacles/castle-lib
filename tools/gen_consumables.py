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

def conditioned(modid, rows):
    """Part 2c2: a file whose rows load only with modid present (an absent optional mod is not a fault, no WARN)."""
    return {"neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": modid}], "rows": rows}


write(f"{FOLDER}/forestry.json", conditioned("forestry", SHORT_MEAD))

# --- blood (part 2c2, §9.4) ---
# Witchery's two blood drinks. "magic_kind": "none" overrides the namespace default (witchery -> witchcraft): blood is a
# drink, not a brew. The wine glass is drinkable only when it holds blood, so a plain item row is enough.
# PROVISIONAL(physiology-consumption-wine_glass): 150 mL, infection chance 0.06 (the design's GUESS values).
# PROVISIONAL(physiology-consumption-bottle_of_blood): 250 mL, infection chance 0.10 (the design's GUESS values).
BLOOD = [
    {"item": "witchery:wine_glass", "magic_kind": "none", "blood_ml": 150, "infection_chance": 0.06},
    {"item": "witchery:bottle_of_blood", "magic_kind": "none", "blood_ml": 250, "infection_chance": 0.10},
]
write(f"{FOLDER}/witchery.json", conditioned("witchery", BLOOD))

# --- the Purge Draught (part 2c2, §9.4.1a) ---
# Its price as data: a witchcraft brew (the magic_costs row below) and 1 hunger (food -1). The item charges it only when it
# took effect (drunk while not ill it does nothing and is not used up).
# PROVISIONAL(physiology-consumption-purge_hunger): 1 hunger (the design's GUESS).
PURGE = [{"item": f"{M}:purge_draught", "magic_kind": "witchcraft", "food": -1}]
write(f"{FOLDER}/purge_draught.json", PURGE)

# The witchcraft price (§7.1 row: fatigue 0.05). PROVISIONAL(physiology-consumption-witchcraft_fatigue): 0.05.
write(f"data/{M}/{M}/magic_costs/witchcraft.json", [{"kind": "witchcraft", "fatigue": 0.05}])

# Cooked blood (a later black pudding): its blood rolls no infection. Ships empty.
write(f"data/{M}/tags/item/cooked_blood.json", {"replace": False, "values": []})

# The Purge recipe: Witchery's cauldron (brewing: a foreign output works, as Witchery's own cauldron_crafting nether wart
# shows), conditioned on witchery. Without Witchery there is no recipe (no blood to drink either).
# PROVISIONAL(physiology-consumption-purge_recipe): mandrake root then wormwood, altar power 0.
write(f"data/{M}/recipe/purge_draught.json", {
    "neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": "witchery"}],
    "type": "witchery:cauldron_brewing",
    "altarPower": 0,
    "dimensionKey": [""],
    "inputItems": [
        {"color": -10197986, "itemStack": {"count": 1, "id": "witchery:mandrake_root"}, "order": 0},
        {"color": -9741778, "itemStack": {"count": 1, "id": "witchery:wormwood"}, "order": 1},
    ],
    "outputItem": {"count": 1, "id": f"{M}:purge_draught"},
})

# Vanilla potion art by reference: layer0 (the liquid) takes the tint (client/PhysicColors), layer1 is the bottle.
write(f"assets/{M}/models/item/purge_draught.json", {
    "parent": "minecraft:item/generated",
    "textures": {"layer0": "minecraft:item/potion_overlay", "layer1": "minecraft:item/potion"},
})

merge(f"assets/{M}/lang/en_us.json", {
    "item.castlelib.purge_draught": "Purge Draught",
    # §9.3: a drink whose peak would pass 0.25 is refused
    "castlelib.physiology.retch": "Your stomach heaves; you cannot drink more.",
    # §9.3: vomiting on a fast rise past 0.15
    "castlelib.physiology.vomit": "You retch up what you drank.",
})
print("consumables generated: 3 files, %d rows; witchcraft cost, cooked_blood tag, purge recipe and model"
      % (len(SHORT_MEAD) + len(BLOOD) + len(PURGE)))
