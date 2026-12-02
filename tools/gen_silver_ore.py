"""Castle Lib Otherside silver ores (lq-21): models, blockstates, loot, lang, tags, aspects and worldgen.

Run from anywhere: python -I mods/castle-lib/tools/gen_silver_ore.py
(gen_electrum.py rewrites en_us.json whole and then runs this script, which merges its own keys back in.)

Blocks: castlelib:sculk_stone_silver_ore, castlelib:gloomslate_silver_ore (content/SilverOreContent).
Art: a two-layer cube. Base layer = Deeper Darker's own stone texture by reference (deeperdarker:block/sculk_stone,
deeperdarker:block/gloomslate); overlay = our own fleck sprite (tools/gen_silver_ore_art.py), render type cutout.
Loot: mirrors The Silver Age 1.4.0's deepslate_silver_ore loot table (silk touch -> the block; else raw silver,
uniform 1-3, fortune ore_drops, explosion decay).
Aspects: the same list as our "#c:ores/silver" entry in base_aspects.json (user's table: T5 M10 D5 O9), copied by item id.
Worldgen: modelled on The Silver Age's ore_silver (size 10, buried discard 0.5, count 5, trapezoid), over the Otherside's
full height (min_y 0, height 128); every file naming a deeperdarker id carries neoforge:conditions mod_loaded deeperdarker.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources"))
M = "castlelib"
DD = "deeperdarker"
FEATURE = {"type": f"{M}:feature", "feature": "silver_ores"}  # split S1b: a dependent opted in
DD_LOADED = [{"type": "neoforge:mod_loaded", "modid": DD}, FEATURE]

# stone name -> (block id path, base texture, lang name, ore target)
ORES = {
    "sculk_stone": ("sculk_stone_silver_ore", f"{DD}:block/sculk_stone", "Sculk Stone Silver Ore",
                    {"predicate_type": "minecraft:tag_match", "tag": f"{DD}:sculk_stone_replaceables"}),
    "gloomslate": ("gloomslate_silver_ore", f"{DD}:block/gloomslate", "Gloomslate Silver Ore",
                   {"predicate_type": "minecraft:block_match", "block": f"{DD}:gloomslate"}),
}

# Worldgen numbers (The Silver Age 1.4.0 ore_silver + ore_silver_buried; Otherside dimension_type min_y 0, height 128).
ORE_SIZE = 10
ORE_DISCARD = 0.5
ORE_COUNT = 5
OTHERSIDE_BIOMES = [f"{DD}:deeplands", f"{DD}:echoing_forest", f"{DD}:blooming_caverns", f"{DD}:overcast_columns"]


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


def tag(rel, values):
    """A tag file of ours: adds our values to whatever the file already lists (other generators share some files)."""
    path = os.path.join(RES, *rel.split("/"))
    old = []
    if os.path.exists(path):
        with open(path) as f:
            old = json.load(f).get("values", [])
    def key(e):
        return e["id"] if isinstance(e, dict) else e
    # split S1b: our ids are optional entries (the blocks may not be registered); #tag refs stay strings
    new = [v if v.startswith("#") else {"id": v, "required": False} for v in values]
    old = [e if isinstance(e, dict) or e.startswith("#") else {"id": e, "required": False} for e in old]
    have = {key(e) for e in old}
    write(rel, {"replace": False, "values": old + [e for e in new if key(e) not in have]})


def cube_faces(tex):
    return {d: {"uv": [0, 0, 16, 16], "texture": tex, "cullface": d} for d in ("down", "up", "north", "south", "west", "east")}


lang = {}
ids = []
for stone, (name, base, title, target) in ORES.items():
    bid = f"{M}:{name}"
    ids.append(bid)
    overlay = f"{M}:block/{stone}_silver_ore_overlay"
    write(f"assets/{M}/models/block/{name}.json", {
        "parent": "minecraft:block/block",
        "render_type": "minecraft:cutout",
        "textures": {"particle": base, "base": base, "overlay": overlay},
        "elements": [
            {"from": [0, 0, 0], "to": [16, 16, 16], "faces": cube_faces("#base")},
            {"from": [0, 0, 0], "to": [16, 16, 16], "faces": cube_faces("#overlay")},
        ],
    })
    write(f"assets/{M}/models/item/{name}.json", {"parent": f"{M}:block/{name}"})
    write(f"assets/{M}/blockstates/{name}.json", {"variants": {"": {"model": f"{M}:block/{name}"}}})
    lang[f"block.{M}.{name}"] = title

    # loot: The Silver Age's deepslate_silver_ore table, our block in the silk-touch branch
    write(f"data/{M}/loot_table/blocks/{name}.json", {
        "type": "minecraft:block",
        "pools": [{
            "bonus_rolls": 0.0,
            "entries": [{"type": "minecraft:alternatives", "children": [
                {"type": "minecraft:item",
                 "conditions": [{"condition": "minecraft:match_tool", "predicate": {"predicates": {
                     "minecraft:enchantments": [{"enchantments": "minecraft:silk_touch", "levels": {"min": 1}}]}}}],
                 "name": bid},
                {"type": "minecraft:item",
                 "functions": [
                     {"add": False, "count": {"type": "minecraft:uniform", "max": 3.0, "min": 1.0}, "function": "minecraft:set_count"},
                     {"enchantment": "minecraft:fortune", "formula": "minecraft:ore_drops", "function": "minecraft:apply_bonus"},
                     {"function": "minecraft:explosion_decay"}],
                 "name": "thesilverage:raw_silver"},
            ]}],
            "rolls": 1.0,
        }],
        "random_sequence": f"{M}:blocks/{name}",
        # raw silver is The Silver Age's item: without it the table would not parse
        "neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": "thesilverage"}, FEATURE],
    })

    # worldgen
    write(f"data/{M}/worldgen/configured_feature/ore_silver_{stone}.json", {
        "neoforge:conditions": DD_LOADED,
        "type": "minecraft:ore",
        "config": {"size": ORE_SIZE, "discard_chance_on_air_exposure": ORE_DISCARD,
                   "targets": [{"target": target, "state": {"Name": bid}}]},
    })
    write(f"data/{M}/worldgen/placed_feature/ore_silver_{stone}.json", {
        "neoforge:conditions": DD_LOADED,
        "feature": f"{M}:ore_silver_{stone}",
        "placement": [
            {"type": "minecraft:count", "count": ORE_COUNT},
            {"type": "minecraft:in_square"},
            {"type": "minecraft:height_range", "height": {"type": "minecraft:trapezoid",
                                                          "min_inclusive": {"above_bottom": 0},
                                                          "max_inclusive": {"below_top": 0}}},
            {"type": "minecraft:biome"},
        ],
    })

write(f"data/{M}/neoforge/biome_modifier/otherside_silver_ore.json", {
    "neoforge:conditions": DD_LOADED,
    "type": "neoforge:add_features",
    "biomes": OTHERSIDE_BIOMES,
    "features": [f"{M}:ore_silver_{s}" for s in ORES],
    "step": "underground_ores",
})

merge(f"assets/{M}/lang/en_us.json", lang)

# tags (as The Silver Age tags its silver ores; in-ground: c:ores_in_ground/sculk_stone and /gloomslate, the stones'
# own names, as the c: convention names the host stone (stone, deepslate, netherrack))
for kind in ("block", "item"):
    tag(f"data/c/tags/{kind}/ores/silver.json", ids)
    tag(f"data/c/tags/{kind}/ores.json", ["#c:ores/silver"])
    for stone, (name, *_rest) in ORES.items():
        tag(f"data/c/tags/{kind}/ores_in_ground/{stone}.json", [f"{M}:{name}"])
tag("data/minecraft/tags/block/mineable/pickaxe.json", ids)
tag("data/minecraft/tags/block/needs_iron_tool.json", ids)

# aspects: the "#c:ores/silver" list of our own data map, by item id
ap = os.path.join(RES, "data", "thaumaturge", "data_maps", "item", "base_aspects.json")
with open(ap) as f:
    data = json.load(f)
ore_aspects = data["values"]["#c:ores/silver"]
for bid in ids:
    # split S1b: per-entry condition (data map entry object form)
    data["values"][bid] = {"neoforge:conditions": [FEATURE], "value": [dict(e) for e in ore_aspects]}
with open(ap, "w", newline="\n") as f:
    json.dump(data, f, indent=2)
    f.write("\n")
print("silver ores generated;", ids, ore_aspects)
