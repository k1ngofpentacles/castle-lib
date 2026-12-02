"""Castle Lib silver rule ("Witcher rules", lq-18): writes two entity-type tags from the monster census.

Run from anywhere: python -I mods/castle-lib/tools/gen_silver_tag.py
Input:  tools/data/monster-census.tsv (output of the pack-test `castlecensus_monsters`; rerun the census when the
        pack's mob mods change, copy it over, rerun this).
Output: data/thesilverage/tags/entity_type/sensitive_to_silver.json  (every monster that is not "steel for humans")
        data/castlelib/tags/entity_type/not_silver_sensitive.json     (the exclusions)
Every entry is optional, so the jar works in any pack.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
CENSUS = os.path.join(HERE, "data", "monster-census.tsv")
RES = os.path.join(HERE, "..", "src", "main", "resources", "data")

# "Steel for humans": human or human-like beings (design docs/design/castle-lib-lq18-silver-monsters.md).
EXCLUDED = [
    # vanilla illagers and witch (ravager stays in: a beast; zombie villager stays in: undead)
    "minecraft:evoker", "minecraft:illusioner", "minecraft:pillager", "minecraft:vindicator", "minecraft:witch",
    # Thaumaturge cultists, their two portals (structures, not creatures), the taint villager, the pech (a trader people)
    "thaumaturge:cultist_knight", "thaumaturge:cultist_cleric", "thaumaturge:cultist_ranger",
    "thaumaturge:cultist_ranger_captain", "thaumaturge:cultist_leader",
    "thaumaturge:cultist_portal_lesser", "thaumaturge:cultist_portal_greater",
    "thaumaturge:taint_villager", "thaumaturge:pech",
    # Thaumic Concilium humans and the crimson portal
    "thaumicconcilium:crimson_paladin", "thaumicconcilium:crimson_archer", "thaumicconcilium:crimson_ranger",
    "thaumicconcilium:crimson_pontifex", "thaumicconcilium:lesser_crimson_portal",
    # human cultists added with Concilium C2/C3b: the bulwark is a paladin with a shield, the bard a cultist cleric
    "thaumicconcilium:crimson_bulwark", "thaumicconcilium:crimson_bard",
    "thaumicconcilium:samurai", "thaumicconcilium:mad_thaumaturge", "thaumicconcilium:sloppy_alchemist",
    "thaumicconcilium:burned_witch",
    # Witchery humans
    "witchery:hunter", "witchery:baba_yaga",
    # Botania: a copy of the player
    "botania:doppleganger",
]

# Census says silver=Y for these only because of our own earlier file (0.3.1): keep them in our list.
OURS_ALREADY = ["witchery:werewolf", "witchery:vampire"]


def entry(i):
    return {"id": i, "required": False}


def write(rel, values):
    path = os.path.normpath(os.path.join(RES, rel))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump({"replace": False, "values": values}, f, indent=2)
        f.write("\n")
    return path


def main():
    rows = []
    with open(CENSUS, encoding="utf-8") as f:
        header = f.readline().rstrip("\n").split("\t")
        for line in f:
            if line.strip():
                rows.append(dict(zip(header, line.rstrip("\n").split("\t"))))
    excluded = set(EXCLUDED)
    ids = set()
    for r in rows:
        i = r["id"]
        if r["category"] != "monster" or i in excluded:
            continue
        if r["silver"] == "Y" and i not in OURS_ALREADY:
            continue  # already sensitive through The Silver Age's own tag
        ids.add(i)
    ids.update(OURS_ALREADY)
    values = [{"id": "#thaumaturge:tainted", "required": False}, {"id": "#thaumaturge:eldritch", "required": False}]
    values += [entry(i) for i in sorted(ids)]
    p1 = write("thesilverage/tags/entity_type/sensitive_to_silver.json", values)
    p2 = write("castlelib/tags/entity_type/not_silver_sensitive.json", [entry(i) for i in sorted(excluded)])
    census_ids = {r["id"] for r in rows}
    missing = sorted(excluded - census_ids)
    print("census rows: %d, sensitive entries: %d (+2 tags), exclusions: %d" % (len(rows), len(ids), len(excluded)))
    if missing:
        print("exclusions not in this census (other packs): " + ", ".join(missing))
    print(p1)
    print(p2)


if __name__ == "__main__":
    main()
