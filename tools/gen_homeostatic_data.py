"""Writes Castle Lib's Homeostatic data (moved from homeostaticcompat 0.8.0, 2026-12-01). Stdlib only:
python -I tools/gen_homeostatic_data.py from the module root.

One function per data kind. It writes only its own files (drinkable, fluids, biome_category, cave_climate tag), never
clears a folder, and stops before writing if a path already holds different content (see flush()).
"""
import json
import os

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
DATA = os.path.join(ROOT, "src", "main", "resources", "data")


PLANNED = {}


def write_json(rel, obj, sort=True):
    """Queues one file; flush() checks every path for collisions, then writes."""
    PLANNED[rel] = json.dumps(obj, indent=2, sort_keys=sort) + "\n"


def flush():
    """Collision check first: a path that already exists with different content (another generator's, or a hand
    edit) stops the run before anything is written. Rewriting a file with identical content is harmless."""
    clash = []
    for rel in sorted(PLANNED):
        path = os.path.join(DATA, *rel.split("/"))
        if os.path.exists(path):
            with open(path, encoding="utf-8", newline="") as f:
                if f.read() != PLANNED[rel]:
                    clash.append(rel)
    if clash:
        raise SystemExit("COLLISION with existing Castle Lib files, nothing written:\n  " + "\n  ".join(clash))
    for rel, text in PLANNED.items():
        path = os.path.join(DATA, *rel.split("/"))
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
    print("wrote", len(PLANNED), "files")


# PROVISIONAL(drink-values): Homeostatic's own convention for every drink and soup (vanilla mushroom_stew, Farmer's Delight
# milk_bottle / beef_stew ...). Raw (untreated) water uses the Q5-overridden minecraft:water values.
DRINK = {"amount": 3, "effect_chance": 0.0, "effect_duration": 0, "effect_potency": 0, "saturation": 0.7}
RAW_WATER = {"amount": 1, "effect_chance": 0.2, "effect_duration": 200, "effect_potency": 10, "saturation": 0.0}

# Ids confirmed in the demo jars (assets/<ns>/models/item/<id>.json), 2026-12-01. Homeostatic already ships the other
# Farmer's Delight drinks and soups; never overridden here. Homeostatic skips ids that resolve to air, so mods that are
# not installed are harmless (no conditions).
CLEAN = {
    "farmersdelight": ["onion_soup", "bone_broth"],
    "farmersdelight_extended": ["golden_apple_cider"],
    "delighto_flight": ["charged_rose_tea", "sparktricity_soda", "rabbish_juice", "astral_berry_smoothie", "rain_stew",
                        "thunder_fruit_stew", "mushroom_hotpot", "chicken_soup_with_lotus_seeds",
                        "lotus_root_soup_with_pork_ribs", "waxing_crescent_egg_soup"],
    "aquaculturedelight": ["poor_fisher_chowder", "bass_stew", "unusual_fish_soup"],
    "aquaculture": ["turtle_soup"],
    "alexsdelight": ["kangaroo_stew", "acacia_blossom_soup"],
    "fungidelight": ["creamy_morel_soup"],
    "witchery": ["redstone_soup"],
    "create": ["builders_tea"],
}
RAW = {"botania": ["water_bowl"]}
# Drinkable fluids (a bucket or tank of the fluid reaches these through the container's fluid info).
CLEAN_FLUIDS = {"create": ["tea", "chocolate"], "forestry": ["fruit_juice"],
                # USER 2026-12-01: magic waters drink as clean water; their own lore effects come with the
                # effect-map part (Q8), not here.
                "create_thaumaturgy": ["quickened_water"], "thaumaturge": ["purifying"]}

# Base water for drinks whose other effects (alcohol diuresis, raw-blood drain) belong to Castle Lib physiology
# (USER card B2p: split; values from docs/design/castle-lib-physiology.md 9.6, all GUESS scaled from volume).
# Homeostatic applies an entry once per finished use, so multi-swig items (Botania vial 4, flask 6) get it per swig
# (docs/scouting/homeostatic/drink-swigs.md). Thrown Witchery brews never finish a use and get no entry; mana is not
# water (botania:mana_bottle has none). None of these items is a PotionItem, so the entries apply.
SCALED = {
    "witchery:wine_glass": (1, 0.2),            # ~150 mL of blood
    "witchery:bottle_of_blood": (2, 0.2),       # ~250 mL of blood
    "witchery:brew_of_sleeping": (1, 0.3),      # the drunk brews (BrewItem); the other twelve are thrown
    "witchery:brew_of_last_stand": (1, 0.3),
    "witchery:brew_of_the_depths": (1, 0.3),
    "witchery:brew_of_the_grotesque": (1, 0.3),
    "botania:brew_vial": (1, 0.3),              # per swig
    "botania:brew_flask": (1, 0.3),             # per swig
}
SCALED_FLUIDS = {
    "forestry:short_mead": (3, 0.5),            # weak mead ~330 mL at 4 %; physiology's diuresis takes ~0.25 back
}


def scaled(amount, saturation):
    obj = dict(DRINK)
    obj["amount"] = amount
    obj["saturation"] = saturation
    return obj


def drinkables():
    for table, vals in ((CLEAN, DRINK), (RAW, RAW_WATER)):
        for mod, items in table.items():
            for item in items:
                obj = {"type": mod + ":" + item}
                obj.update(vals)
                write_json(mod + "/environment/drinkable/" + item + ".json", obj, sort=False)
    for iid, (amount, sat) in SCALED.items():
        mod, item = iid.split(":")
        obj = {"type": iid}
        obj.update(scaled(amount, sat))
        write_json(mod + "/environment/drinkable/" + item + ".json", obj, sort=False)


def modded_fluids():
    for mod, names in CLEAN_FLUIDS.items():
        for name in names:
            obj = dict(DRINK)
            obj["fluid"] = mod + ":" + name
            write_json(mod + "/environment/fluids/" + name + ".json", obj)
    for fid, (amount, sat) in SCALED_FLUIDS.items():
        mod, name = fid.split(":")
        obj = scaled(amount, sat)
        obj["fluid"] = fid
        write_json(mod + "/environment/fluids/" + name + ".json", obj)


# PROVISIONAL(biome-categories): one table, biome id -> climatesettings BiomeCategory.Type (the nearest bundled analogue
# is the comment). Only biomes climatesettings does not already cover (the demo pack's 148 biomes, 129 covered, 2026-12-01).
# Caves are placed by their own temperature; the magical and otherworldly ones go to the user for a pick (see the notes).
BIOME_CATEGORIES = {
    # ordinary biomes
    "minecraft:dappled_forest": "FOREST",              # VanillaBackport; birch_forest / forest (0.6, 0.6)
    "minecraft:pale_garden": "FOREST",                 # VanillaBackport; dark_forest (0.7, 0.8)
    "minecraft:sulfur_caves": "UNDERGROUND",           # VanillaBackport; dripstone_caves (0.8, 0.4)
    "terralith:deep_warm_ocean": "WARM_OCEAN",         # minecraft:warm_ocean (deep_lukewarm_ocean is the runner-up)
    # caves, by their own temperature
    "yungscavebiomes:frosted_caves": "ICY",            # t 0; no cold cave type exists, so the icy type
    "yungscavebiomes:lost_caves": "DESERT",            # t 2.0; hottest dry overworld type
    "deeperdarker:blooming_caverns": "ICY",            # t -0.3, d 0.2
    "deeperdarker:deeplands": "ICY",                   # t -0.5, d -0.5
    "deeperdarker:echoing_forest": "COLD_FOREST",      # t 0.3, d 0.5
    "deeperdarker:overcast_columns": "UNDERGROUND",    # t 0.6, d 0.2
    # magical or otherworldly: USER 2026-12-01 (Tainted Lands BOG, dungeon void UNDERGROUND; the rest as picked)
    "thaumaturge:eerie": "DRYLAND",                    # t 0.8, d 0.0, no precipitation
    "thaumaturge:eldritch": "PLAINS",                  # t 0.8, d 0.2
    "thaumaturge:magical_forest": "FOREST",            # t 0.8, d 0.4
    "thaumaturge:magical_forest_caves": "FOREST",      # as magical_forest
    "thaumaturge:tainted_lands": "BOG",                # t 0.5, d 0.5; USER 2026-12-01: clammy blight
    "madmans_dreams:dream": "COLD_DESERT",             # t 0.5, d 0.0, no precipitation
    "neovitae:dungeon_void": "UNDERGROUND",            # t 1.0, d 1.0; USER 2026-12-01: enclosed dungeon
    "thaumicconcilium:causal_bouillon": "COLD_DESERT", # t 0.5, d 0.0, no precipitation
}


def biome_categories():
    for biome, cat in BIOME_CATEGORIES.items():
        ns, path = biome.split(":")
        write_json(ns + "/environment/biome_category/" + path + ".json", {"biome": biome, "category": cat})


# Real cave biomes (4a): underground, Homeostatic samples one of these instead of Lush Caves. Since 0.8.0 the tag is Homeostatic's
# own (homeostatic:cave_climate; the castle fork ships #c:is_cave and minecraft:sulfur_caves) and this file adds the pack cave
# biomes (the tags from both jars merge). All "required": false, so an absent mod costs nothing.
CAVE_CLIMATE = [
    "yungscavebiomes:frosted_caves",      # YUNG's Cave Biomes (also in #c:is_cave there)
    "yungscavebiomes:lost_caves",         # YUNG's Cave Biomes (also in #c:is_cave there)
    "thaumaturge:magical_forest_caves",   # Thaumaturge: not in #c:is_cave
]


def cave_tag():
    write_json("homeostatic/tags/worldgen/biome/cave_climate.json",
               {"replace": False, "values": [{"id": b, "required": False} for b in CAVE_CLIMATE]}, sort=False)


def main():
    drinkables()
    modded_fluids()
    biome_categories()
    cave_tag()
    flush()


if __name__ == "__main__":
    main()
