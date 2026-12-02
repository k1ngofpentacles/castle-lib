"""Castle Lib spawn ring: writes the entity-type tag of things a ring spawn keeps clear of.

Run from anywhere: python -I mods/castle-lib/tools/gen_spawn_ring.py
Output: data/castlelib/tags/entity_type/spawn_ring_blockers.json (every entry optional, so the jar works without Create).

Create ids verified 2026-12-01 in create-1.21.1-6.0.10.jar (demo pack), `javap -c -constants com.simibubi.create.AllEntityTypes`:
the <clinit> passes the strings "contraption", "stationary_contraption", "gantry_contraption", "carriage_contraption" to
`contraption(String, ...)` (fields ORIENTED_CONTRAPTION, CONTROLLED_CONTRAPTION, GANTRY_CONTRAPTION, CARRIAGE_CONTRAPTION).
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "..", "src", "main", "resources", "data")

BLOCKERS = [
    "create:contraption",
    "create:stationary_contraption",
    "create:gantry_contraption",
    "create:carriage_contraption",
]


def main():
    path = os.path.normpath(os.path.join(RES, "castlelib", "tags", "entity_type", "spawn_ring_blockers.json"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump({"replace": False, "values": [{"id": i, "required": False} for i in BLOCKERS]}, f, indent=2)
        f.write("\n")
    print("wrote", path)


if __name__ == "__main__":
    main()
