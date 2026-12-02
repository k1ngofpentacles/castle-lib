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

# --- wine (part 2c4, §9.9; user B2x-B2z) ---
# One swig is one glass (a bottle gives 4): 14 g ethanol (150 mL at 12 %), fortified 24 g (150 mL at 20 %). Wine pays no
# witchcraft cost (magic_kind none, the items are in our namespace so the default would be none anyway), vanilla food 0.
# PROVISIONAL(physiology-consumption-wine_glass): 14 g; PROVISIONAL(physiology-consumption-fortified_glass): 24 g.
WINE_G = 14
FORTIFIED_G = 24
WINE = [
    {"item": f"{M}:wine_bottle", "ethanol_g": WINE_G, "magic_kind": "none", "food": 0},
    {"item": f"{M}:fortified_wine_bottle", "ethanol_g": FORTIFIED_G, "magic_kind": "none", "food": 0},
]
write(f"{FOLDER}/wine.json", WINE)

# --- the Purge Draught (part 2c2, §9.4.1a) ---
# Its price as data: a witchcraft brew (the magic_costs row below) and 1 hunger (food -1). The item charges it only when it
# took effect (drunk while not ill it does nothing and is not used up).
# PROVISIONAL(physiology-consumption-purge_hunger): 1 hunger (the design's GUESS).
PURGE = [{"item": f"{M}:purge_draught", "magic_kind": "witchcraft", "food": -1}]
write(f"{FOLDER}/purge_draught.json", PURGE)

# The witchcraft price (§7.1 row: fatigue 0.05). PROVISIONAL(physiology-consumption-witchcraft_fatigue): 0.05.
write(f"data/{M}/{M}/magic_costs/witchcraft.json", [{"kind": "witchcraft", "fatigue": 0.05}])

# --- magic brews (part 2c3, §9.5, §9.5.1) ---
# Every drunk brew pays its kind's §7.1 row once (Consumables.drinkMagic). Read literally: only witchcraft and
# thaumaturgy charge per drink. Mana costs the body nothing; alchemy has no §7.1 cost; the eldritch pay through their warp;
# blood pays per heart given (no such drink yet). The empty rows exist so every kind resolves.
# PROVISIONAL(physiology-consumption-thaumaturgy_fatigue): 0.02 (§9.5.1 GUESS, the mind-work rate for one short use).
KIND_COSTS = {
    "mana": {},
    "thaumaturgy": {"fatigue": 0.02},
    "alchemy": {},
    "eldritch": {},
    "blood": {},
}
for kind, cost in KIND_COSTS.items():
    write(f"data/{M}/{M}/magic_costs/{kind}.json", [dict({"kind": kind}, **cost)])

# Stimulant effects (§9.5: an effect that speeds or strengthens): a drink that applies one masks fatigue for the effect's
# length. Vanilla ids here; optional mods' in conditioned files.
write(f"{FOLDER}/stimulants.json", [{"stimulant_effects": [
    "minecraft:speed", "minecraft:haste", "minecraft:strength", "minecraft:jump_boost"]}])
# Witchery's Last Stand (§9.5 names it): effect id witchery:last_stand (javap of witchery-0.5.42, WitcheryMobEffects).
write(f"{FOLDER}/stimulants_witchery.json", conditioned("witchery", [{"stimulant_effects": ["witchery:last_stand"]}]))

# Botania (mana kind by namespace): the brew vial and flask (their brew's effects decide the stimulant mask) and Mana in
# a Bottle (its extra body roll from the bottle's own seed, mana_jolt).
BOTANIA = [
    {"item": "botania:brew_vial"},
    {"item": "botania:brew_flask"},
    {"item": "botania:mana_bottle", "mana_jolt": True},
]
write(f"{FOLDER}/botania.json", conditioned("botania", BOTANIA))

# Witchery's four drunk brews (scout: BrewItem subclasses with UseAnim.DRINK), witchcraft by namespace. Only Last Stand is a
# stimulant (§9.5). The thrown brews (ThrowableBrewItem) are not drunk and get no row.
WITCHERY_BREWS = [
    {"item": "witchery:brew_of_sleeping"},
    {"item": "witchery:brew_of_last_stand", "stimulant": True},
    {"item": "witchery:brew_of_the_depths"},
    {"item": "witchery:brew_of_the_grotesque"},
]
write(f"{FOLDER}/witchery_brews.json", conditioned("witchery", WITCHERY_BREWS))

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
print("consumables generated: 7 files, %d rows; 6 kind costs, cooked_blood tag, purge recipe and model"
      % (len(SHORT_MEAD) + len(BLOOD) + len(PURGE) + len(BOTANIA) + len(WITCHERY_BREWS) + 2))
