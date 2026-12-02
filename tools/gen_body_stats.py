"""Castle Lib built-in body stats (physiology step 3, the body-modifier API; build note
docs/design/castle-lib-physiology-build.md "Step 3"; horizons-schools §3.1, §4.2).

Writes data/castlelib/castlelib/body_stat/*.json, the datapack registry castlelib:body_stat read by
physiology.modifier.BodyStats. Run from the module root: python -I tools/gen_body_stats.py (gen_electrum.py runs it).
Never hand-edit the JSON. Other mods add stats with their own JSON under data/<ns>/castlelib/body_stat/.

Fields: side gain|cost (USER T3: a stat is one or the other, never both); combine product (multiplier rows, neutral 1) or
sum (point rows, neutral 0); direction up|down = the way a row may move the value: for a gain the way that is good for the
player, for a cost the way that makes the cost higher; floor and ceiling clamp the total once, after every source.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources"))
FOLDER = os.path.join(RES, "data", "castlelib", "castlelib", "body_stat")


def stat(side, combine, direction, neutral, floor, ceiling):
    return {"side": side, "combine": combine, "direction": direction, "neutral": neutral, "floor": floor,
            "ceiling": ceiling}


def gain_up(ceiling):
    return stat("gain", "product", "up", 1.0, 1.0, ceiling)


STATS = {
    # --- gains (product) ---
    # horizons §4.2: Fitting rent x tuning stops at x2.3 (the brief's one fixed ceiling).
    "reserve_refill": gain_up(2.3),
    # PROVISIONAL(physiology-stat-reserve_cap): x1.25 (a quarter more tank at most).
    "reserve_cap": gain_up(1.25),
    # A gain makes the crash shorter (direction down).
    # PROVISIONAL(physiology-stat-crash_length): floor x0.5.
    "crash_length": stat("gain", "product", "down", 1.0, 0.5, 1.0),
    # PROVISIONAL(physiology-stat-strain_clearing): x3 (a 2d restorative's x2 fits under it).
    "strain_clearing": gain_up(3.0),
    # PROVISIONAL(physiology-stat-mask_ceiling): x1.5 (12 min in 40 becomes at most 18).
    "mask_ceiling": gain_up(1.5),
    # PROVISIONAL(physiology-stat-dodge_iframes): x1.5 (Prompt's path reaches x1.25, horizons §4.2a).
    "dodge_iframes": gain_up(1.5),
    # PROVISIONAL(physiology-stat-block_window): x1.5.
    "block_window": gain_up(1.5),
    # PROVISIONAL(physiology-stat-poise): x1.5.
    "poise": gain_up(1.5),
    # Part 2d's Relaxing Tobacco row (timed adrenaline_fall x2) reads through this stat; kept so 2d's data still works.
    # PROVISIONAL(physiology-stat-adrenaline_fall): x4.
    "adrenaline_fall": gain_up(4.0),
    # --- costs (product) ---
    # PROVISIONAL(physiology-stat-strain_per_action): x2.3 (horizons §3.1: rent never past x2.3 of the bare body).
    "strain_per_action": stat("cost", "product", "up", 1.0, 1.0, 2.3),
    # A cost makes the surge peak smaller (direction down).
    # PROVISIONAL(physiology-stat-adrenaline_peak): floor x0.5.
    "adrenaline_peak": stat("cost", "product", "down", 1.0, 0.5, 1.0),
    # PROVISIONAL(physiology-stat-glycogen_burn): x2.3 (as strain per action).
    "glycogen_burn": stat("cost", "product", "up", 1.0, 1.0, 2.3),
    # --- point cost (sum, fatigue 0..1; horizons §3.1 "+2 (of 100)" is a per_unit of 0.02) ---
    # PROVISIONAL(physiology-stat-fatigue_floor): ceiling 0.5.
    "fatigue_floor": stat("cost", "sum", "up", 0.0, 0.0, 0.5),
}

os.makedirs(FOLDER, exist_ok=True)
for name, body in STATS.items():
    with open(os.path.join(FOLDER, name + ".json"), "w", newline="\n") as f:
        json.dump(body, f, indent=2)
        f.write("\n")
print(f"body stats generated: {len(STATS)} files")
