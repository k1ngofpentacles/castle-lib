"""Castle Lib electrum (0.5.0): writes models, blockstate, loot table, lang, tags, recipes and aspects.

Run from anywhere: python -I mods/castle-lib/tools/gen_electrum.py
No texture files: vanilla gold textures by reference, tinted in code (client.ElectrumColors).
Aspects: per-aspect average of Thaumaturge's gold and our silver (missing = 0), rounded down, under 1 dropped.
The block has no entry: the host raises a storage block to nine times its ingot (as for silver).
Merged into data/thaumaturge/data_maps/item/base_aspects.json without touching other entries.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources"))
M = "castlelib"

# Thaumaturge 1.1.1 base_aspects.json, "#c:ingots/gold" and "#c:nuggets/gold"; silver from our own data map.
GOLD = {"ingot": {"metallum": 10, "desiderium": 10}, "nugget": {"metallum": 1, "desiderium": 1}}
SILVER = {"ingot": {"metallum": 10, "desiderium": 5, "ordo": 9}, "nugget": {"metallum": 1, "ordo": 1}}


def write(rel, obj):
    path = os.path.join(RES, *rel.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", newline="\n") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def feature(name):
    """The split S1b data condition: the feature is requested by a dependent (castlelib:feature)."""
    return {"type": f"{M}:feature", "feature": name}


def optional(values):
    """Tag entries that name our feature-gated ids are optional (the id may not be registered); #tag refs stay strings."""
    return [v if v.startswith("#") else {"id": v, "required": False} for v in values]


def tag(rel, values):
    write(rel, {"replace": False, "values": optional(values)})


# The look switch. "sprites": our own drawn textures (tools/gen_electrum_sprites.py), no tintindex.
# "iron_tint": vanilla iron textures by reference with a tintindex; then ALSO set ElectrumColors.SPRITES_LOOK = false.
LOOK = "iron_tint"
SPRITES = LOOK == "sprites"


def faces():
    f = {}
    for d in ("down", "up", "north", "south", "west", "east"):
        f[d] = {"uv": [0, 0, 16, 16], "texture": "#all", "cullface": d}
        if not SPRITES:
            f[d]["tintindex"] = 0
    return f


# models
ITEM_TEX = {"electrum_ingot": (f"{M}:item/electrum_ingot", "minecraft:item/iron_ingot"),
            "electrum_nugget": (f"{M}:item/electrum_nugget", "minecraft:item/iron_nugget")}
for n, (own, iron) in ITEM_TEX.items():
    write(f"assets/{M}/models/item/{n}.json",
          {"parent": "minecraft:item/generated", "textures": {"layer0": own if SPRITES else iron}})
BLOCK_TEX = f"{M}:block/electrum_block" if SPRITES else "minecraft:block/iron_block"
write(f"assets/{M}/models/block/electrum_block.json", {
    "textures": {"all": BLOCK_TEX, "particle": BLOCK_TEX},
    "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces()}],
})
write(f"assets/{M}/models/item/electrum_block.json", {"parent": f"{M}:block/electrum_block"})
write(f"assets/{M}/blockstates/electrum_block.json", {"variants": {"": {"model": f"{M}:block/electrum_block"}}})
write(f"assets/{M}/lang/en_us.json", {
    "item.castlelib.electrum_ingot": "Electrum Ingot",
    "item.castlelib.electrum_nugget": "Electrum Nugget",
    "block.castlelib.electrum_block": "Block of Electrum",
    # combat P4 dodge (the module's only lang file is written here)
    "key.categories.castlelib": "Castle Lib",
    "key.castlelib.dodge": "Dodge",
    # menu wheel P1: the one menu key (tap = last menu, hold = the wheel)
    "key.castlelib.menu": "Menu",
    # dynamic keybinds P1: the Controls screen button (keys/client/ControlsFilter)
    "castlelib.keys.show_unavailable": "Show unavailable keys",
    "castlelib.keys.show_unavailable.short": "Show all",
    "castlelib.keys.hide_unavailable": "Hide unavailable keys",
    "castlelib.keys.hide_unavailable.short": "Hide",
})

# loot
write(f"data/{M}/loot_table/blocks/electrum_block.json", {
    "neoforge:conditions": [feature("electrum")],
    "type": "minecraft:block",
    "pools": [{"rolls": 1.0, "bonus_rolls": 0.0,
               "conditions": [{"condition": "minecraft:survives_explosion"}],
               "entries": [{"type": "minecraft:item", "name": f"{M}:electrum_block"}]}],
    "random_sequence": f"{M}:blocks/electrum_block",
})

# tags
ING, NUG, BLK = f"{M}:electrum_ingot", f"{M}:electrum_nugget", f"{M}:electrum_block"
tag("data/c/tags/item/ingots/electrum.json", [ING])
tag("data/c/tags/item/nuggets/electrum.json", [NUG])
tag("data/c/tags/item/storage_blocks/electrum.json", [BLK])
tag("data/c/tags/block/storage_blocks/electrum.json", [BLK])
tag("data/c/tags/item/ingots.json", ["#c:ingots/electrum"])
tag("data/c/tags/item/nuggets.json", ["#c:nuggets/electrum"])
tag("data/c/tags/item/storage_blocks.json", ["#c:storage_blocks/electrum"])
tag("data/c/tags/block/storage_blocks.json", ["#c:storage_blocks/electrum"])
tag("data/minecraft/tags/block/mineable/pickaxe.json", [BLK])
tag("data/minecraft/tags/block/needs_iron_tool.json", [BLK])
tag("data/minecraft/tags/block/beacon_base_blocks.json", [BLK])

# recipes
def shapeless(ing, count, result, rcount):
    return {"neoforge:conditions": [feature("electrum")],
            "type": "minecraft:crafting_shapeless", "category": "misc",
            "ingredients": [{"item": ing}] * count, "result": {"id": result, "count": rcount}}

def shaped9(ing, result):
    return {"neoforge:conditions": [feature("electrum")],
            "type": "minecraft:crafting_shaped", "category": "misc", "pattern": ["###", "###", "###"],
            "key": {"#": {"item": ing}}, "result": {"id": result, "count": 1}}

write(f"data/{M}/recipe/electrum_ingot_from_nuggets.json", shaped9(NUG, ING))
write(f"data/{M}/recipe/electrum_nuggets_from_ingot.json", shapeless(ING, 1, NUG, 9))
write(f"data/{M}/recipe/electrum_block_from_ingots.json", shaped9(ING, BLK))
write(f"data/{M}/recipe/electrum_ingots_from_block.json", shapeless(BLK, 1, ING, 9))
write(f"data/{M}/recipe/mixing/electrum_ingot.json", {
    "neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": "create"}, feature("electrum")],
    "type": "create:mixing",
    "heat_requirement": "heated",
    "ingredients": [{"tag": "c:ingots/gold"}, {"tag": "c:ingots/silver"}],
    "results": [{"count": 2, "id": ING}],
})

# aspects
def avg(kind):
    out = []
    for a in sorted(set(GOLD[kind]) | set(SILVER[kind])):
        v = (GOLD[kind].get(a, 0) + SILVER[kind].get(a, 0)) // 2
        if v >= 1:
            out.append({"aspect": f"thaumaturge:{a}", "amount": v})
    return out

ap = os.path.join(RES, "data", "thaumaturge", "data_maps", "item", "base_aspects.json")
with open(ap) as f:
    data = json.load(f)
# split S1b: per-entry condition (a data map entry may be {"neoforge:conditions": [...], "value": ...})
data["values"]["#c:ingots/electrum"] = {"neoforge:conditions": [feature("electrum")], "value": avg("ingot")}
data["values"]["#c:nuggets/electrum"] = {"neoforge:conditions": [feature("electrum")], "value": avg("nugget")}
with open(ap, "w", newline="\n") as f:
    json.dump(data, f, indent=2)
    f.write("\n")
print("electrum generated;", avg("ingot"), avg("nugget"))

# en_us.json was rewritten whole above: rerun the silver-ore generator so its keys (merged) come back (lq-21).
import runpy
runpy.run_path(os.path.join(HERE, "gen_silver_ore.py"), run_name="__main__")
# the restoratives' refusal line (physiology part 2d) is merged the same way
runpy.run_path(os.path.join(HERE, "gen_restoratives.py"), run_name="__main__")
# the built-in body stats (physiology step 3, castlelib:body_stat)
runpy.run_path(os.path.join(HERE, "gen_body_stats.py"), run_name="__main__")
# the consumables table and the alcohol lines (physiology part 2c1)
runpy.run_path(os.path.join(HERE, "gen_consumables.py"), run_name="__main__")
# wine and fortified wine (physiology part 2c4)
runpy.run_path(os.path.join(HERE, "gen_wine.py"), run_name="__main__")
# the animation settings' names and tooltips for the config screen (animation batch 1 needs)
runpy.run_path(os.path.join(HERE, "gen_anim_lang.py"), run_name="__main__")
# the sound events (lq-406e part 3): sounds.json and the subtitle lines
runpy.run_path(os.path.join(HERE, "gen_sounds.py"), run_name="__main__")
