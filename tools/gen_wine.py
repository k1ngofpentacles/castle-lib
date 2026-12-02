"""Castle Lib wine (physiology part 2c4, design §9.9; user B2x-B2z). Run from the module root: python -I tools/gen_wine.py
(gen_electrum.py runs it after the consumables). Never hand-edit the JSON.

Writes: item models (bottles on vanilla potion art by reference, buckets as NeoForge fluid containers), liquid block states
and models (particle only; the fluid itself is drawn from vanilla water's textures, tinted in code), lang merges, and the
recipes, every file conditioned on the mods it needs (an absent optional mod is no fault):
  - Forestry Fermenter: fruit juice + an item -> wine (forestry:fermenter, id field required by its codec)
  - Create mixing: wine 750 + forestry:ethanol 250 -> fortified wine 1000, no heat
  - Create filling: glass bottle + 600 mB -> bottle, per kind
Forestry's Bottler takes no data recipes (BottlerRecipe is built from the item's fluid handler capability), so it has none.
The consumable rows (ethanol_g) are in gen_consumables.py, the Homeostatic water entries in gen_homeostatic_data.py.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources"))
M = "castlelib"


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


def cond(*mods):
    return [{"type": "neoforge:mod_loaded", "modid": m} for m in mods]


KINDS = {"wine": "Wine", "fortified_wine": "Fortified Wine"}

for kind in KINDS:
    # bottle: vanilla potion art by reference, layer0 tinted (client/PhysicColors)
    write(f"assets/{M}/models/item/{kind}_bottle.json", {
        "parent": "minecraft:item/generated",
        "textures": {"layer0": "minecraft:item/potion_overlay", "layer1": "minecraft:item/potion"},
    })
    # bucket: NeoForge's fluid container model draws the fluid with its tint
    write(f"assets/{M}/models/item/{kind}_bucket.json", {
        "parent": "neoforge:item/bucket",
        "fluid": f"{M}:{kind}",
        "loader": "neoforge:fluid_container",
    })
    write(f"assets/{M}/blockstates/{kind}.json", {"variants": {"": {"model": f"{M}:block/{kind}"}}})
    write(f"assets/{M}/models/block/{kind}.json", {"textures": {"particle": "minecraft:block/water_still"}})

lang = {"item.castlelib.wine_bottle.swigs": "Glasses left: %s/%s"}
for kind, name in KINDS.items():
    lang[f"item.{M}.{kind}_bottle"] = f"Bottle of {name}"
    lang[f"item.{M}.{kind}_bucket"] = f"Bucket of {name}"
    lang[f"block.{M}.{kind}"] = name
    lang[f"fluid_type.{M}.{kind}"] = name
merge(f"assets/{M}/lang/en_us.json", lang)

# --- Forestry Fermenter: fruit juice + an item -> wine ---
# Values as Forestry's own mead (data/forestry/recipe/fermenter/honeydew.json: fermentationValue 500, modifier 1.0, fluid
# amount 1). PROVISIONAL(physiology-consumption-wine_ferment): the same numbers for every wine input.
FERMENT_VALUE = 500
FERMENT_MODIFIER = 1.0
INPUTS = [
    # (recipe name, item, mods the file needs)
    ("sugar", "minecraft:sugar", ["forestry"]),
    ("sweet_berries", "minecraft:sweet_berries", ["forestry"]),
    ("cherry", "forestry:cherry", ["forestry"]),
    ("plum", "forestry:plum", ["forestry"]),
    ("rowan_berries", "witchery:rowan_berries", ["forestry", "witchery"]),
]
for berry in ["bilberry", "blackberry", "blueberry", "cloudberry", "cranberry", "raspberry", "strawberry", "wild_strawberry"]:
    INPUTS.append((berry, f"forestryadditions:{berry}", ["forestry", "forestryadditions"]))
for name, item, mods in INPUTS:
    write(f"data/{M}/recipe/wine/ferment_{name}.json", {
        "neoforge:conditions": cond(*mods),
        "type": "forestry:fermenter",
        "id": f"{M}:wine/ferment_{name}",
        "resource": {"item": item},
        "fermentationValue": FERMENT_VALUE,
        "modifier": FERMENT_MODIFIER,
        "fluidResource": {"amount": 1, "id": "forestry:fruit_juice"},
        "output": f"{M}:wine",
    })

# --- Create mixing: wine + ethanol -> fortified wine (no heat) ---
# PROVISIONAL(physiology-consumption-fortify-ratio): 750 mB wine + 250 mB ethanol -> 1000 mB (about 20 %).
write(f"data/{M}/recipe/wine/fortify.json", {
    "neoforge:conditions": cond("create", "forestry"),
    "type": "create:mixing",
    "ingredients": [
        {"type": "neoforge:single", "amount": 750, "fluid": f"{M}:wine"},
        {"type": "neoforge:single", "amount": 250, "fluid": "forestry:ethanol"},
    ],
    "results": [{"amount": 1000, "id": f"{M}:fortified_wine"}],
})

# --- Create filling: glass bottle + 600 mB -> bottle (4 glasses of 150 mL) ---
# PROVISIONAL(physiology-consumption-wine_fill): 600 mB a bottle.
for kind in KINDS:
    write(f"data/{M}/recipe/wine/fill_{kind}_bottle.json", {
        "neoforge:conditions": cond("create"),
        "type": "create:filling",
        "ingredients": [
            {"item": "minecraft:glass_bottle"},
            {"type": "neoforge:single", "amount": 600, "fluid": f"{M}:{kind}"},
        ],
        "results": [{"id": f"{M}:{kind}_bottle"}],
    })

print("wine generated: %d fermenter recipes, mixing, 2 fillings, 2 bottles, 2 buckets, 2 liquid blocks" % len(INPUTS))
