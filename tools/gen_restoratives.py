"""Castle Lib restoratives (physiology part 2d; design docs/design/castle-lib-physiology.md §7.2, §7.2a).

Writes data/castlelib/castlelib/restoratives/*.json (rows read by physiology.restore.Restoratives) and merges the refusal
line into en_us.json. Run from the module root: python -I tools/gen_restoratives.py (gen_electrum.py, which rewrites
en_us.json whole, runs this afterwards). Never hand-edit the JSON.

Rows only for existing items of §7.2 whose ids the pack index confirms (python -I tools/autodev/packindex.py, 2026-12-02).
A row is keyed by exactly one of item, effect, id. Item rows fire when the item's use finishes (eaten, drunk); items eaten
as placed blocks (vanilla cake, thaumadditions:cake, forbiddenmagic:arcane_cake) and inedible items (forestry:royal_jelly is
a plain item in Forestry 3.0.0-alpha9) never finish a use, so they have no row. Bases tobacco is consumed inside the pipe's
use, so its rows are id rows the Bases lane calls (Body.applyTimed(player, id)) from SmokingPipeItem.

Every number is a lane pick, tagged PROVISIONAL(physiology-restore-<row>) here.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources"))
M = "castlelib"
FOLDER = f"data/{M}/{M}/restoratives"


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


def item(id_, *verbs):
    return {"item": id_, "verbs": list(verbs)}


def code_id(id_, *verbs):
    return {"id": id_, "verbs": list(verbs)}


def refill(what, amount):
    return {"verb": "refill", "what": what, "amount": amount}


def timed(stat, multiplier, ticks):
    return {"verb": "timed", "stat": stat, "multiplier": multiplier, "ticks": ticks}


def borrow(ticks, return_scale):
    return {"verb": "borrow", "ticks": ticks, "return_scale": return_scale}


MINUTE = 20 * 60  # real ticks

# --- alchemy and artifice (§7.2 row "Alchemy and artifice") ---
# Rosehip Syrup clears the crash tremor, not its penalties (§7.2: it treats symptoms). No number.
ROSEHIP = item("thaumicbases:rosehip_syrup", {"verb": "clear_tremor"})

# Saturating Tobacco (thaumicbases:tobacco_hunger): fatigue hidden 10 min, then returned x1.2 (§7.2).
# PROVISIONAL(physiology-restore-saturating_tobacco): 10 min and x1.2 are the design's GUESS values.
SATURATING_TOBACCO = code_id("thaumicbases:tobacco_hunger", borrow(10 * MINUTE, 1.2))

# Relaxing Tobacco (thaumicbases:tobacco_sanity): adrenaline falls twice as fast (§7.2).
# PROVISIONAL(physiology-restore-relaxing_tobacco): x2 from the design; the 5 min length is a lane pick (the design
# gives none).
RELAXING_TOBACCO = code_id("thaumicbases:tobacco_sanity", timed("adrenaline_fall", 2.0, 5 * MINUTE))

# Cakes, honey: fast glycogen (§7.2: carbohydrate refuels fastest). Glycogen 1.0 = full; a fed day refills it whole.
# PROVISIONAL(physiology-restore-honey_bottle): +0.25.
HONEY_BOTTLE = item("minecraft:honey_bottle", refill("glycogen", 0.25))
# PROVISIONAL(physiology-restore-honeyed_slice): +0.15 (Forestry's honeyed bread).
HONEYED_SLICE = item("forestry:honeyed_slice", refill("glycogen", 0.15))
# PROVISIONAL(physiology-restore-cake_slice): +0.2 (Farmer's Delight cake slice).
CAKE_SLICE = item("farmersdelight:cake_slice", refill("glycogen", 0.2))
# PROVISIONAL(physiology-restore-cheesecake_slice): +0.2 (Farmer's Delight sweet berry cheesecake slice).
CHEESECAKE_SLICE = item("farmersdelight:sweet_berry_cheesecake_slice", refill("glycogen", 0.2))

# Part 2c2 (§9.4.1 table): Rosehip also soothes the gut infection's cramps and fever floor for one game day.
# PROVISIONAL(physiology-infection-rosehip_days): 1 game day (the design's GUESS).
ROSEHIP["verbs"].append({"verb": "soothe_infection", "days": 1})


def conditioned(modid, rows):
    """Part 2c2: a file whose rows load only with modid present (an absent optional mod is not a fault, no WARN)."""
    return {"neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": modid}], "rows": rows}


# Every optional-mod item row sits in a file conditioned on its mod (part 2c2). The tobacco id rows name no item (the
# Bases lane calls them), so they stay unconditioned; vanilla rows stay unconditioned.
FILES = {
    "thaumicbases.json": conditioned("thaumicbases", [ROSEHIP]),
    "thaumicbases_tobacco.json": [SATURATING_TOBACCO, RELAXING_TOBACCO],
    "sweets.json": [HONEY_BOTTLE],
    "sweets_forestry.json": conditioned("forestry", [HONEYED_SLICE]),
    "sweets_farmersdelight.json": conditioned("farmersdelight", [CAKE_SLICE, CHEESECAKE_SLICE]),
}
for name, body in FILES.items():
    write(f"{FOLDER}/{name}", body)

merge(f"assets/{M}/lang/en_us.json", {
    # §7.2a: the body refuses a brew at Lees 1.0
    "castlelib.physiology.steeped": "The body will take no more steeping.",
})
print("restoratives generated: %d files, 7 rows" % len(FILES))
