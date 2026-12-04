"""Castle Lib animation signals (animation batch 0 part C, build note section 3). Run from the module root:
python -I tools/gen_anim_signals.py. Never hand-edit the JSON.

Writes the twelve signals Castle Lib ships to src/main/resources/data/castlelib/castlelib/anim_signals/<name>.json:
{"tell": bool, "hold": bool, "cancels": [layer...], "max_ticks": int}. A tell clips goes on the tell layer and cancels the
gesture layer; a hold stays on the entity and is re-sent to a late joiner. max_ticks 200 is a GUESS (lane call), said in each
file's _note. Signal indices are the ids sorted, built at load, never written here.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources", "data", "castlelib", "castlelib", "anim_signals"))

TELLS = {"stagger", "hitstun", "perfect_block", "guard_broken", "dodge", "perfect_dodge", "fizzle", "cast_telegraph", "panic_press"}
HOLDS = {"stagger", "braced", "guard_broken"}
NAMES = ["strike", "hitstun", "braced", "stagger", "stagger_end", "block_hit", "perfect_block", "guard_broken", "dodge",
         "perfect_dodge", "fizzle", "cast_telegraph", "strike_land", "release", "panic_press", "knockback", "staggered_action"]
NOTES = {
    "dodge": "arg = direction | noDirection << 2 (lq-375): arg & 3 is the direction (0 front, 1 back, 2 left, 3 right); bit 2 (value 4) "
             "is set when no direction was held (a backstep: 5); the own client delivers it locally at the press",
    "panic_press": "lq-375: a dodge pressed during hitstun (the panic roll's press), once per stun; one-shot, arg 0; the pressing "
                   "client delivers it locally, the server sends it to the trackers only",
    "knockback": "lq-377: a knockback that moves the entity (strength after knockback resistance above 0); one-shot, arg = direction | tier << 2: "
                 "direction (bits 0-1) as hitstun (0 pushed from the front and carried back, 1 behind, 2 left, 3 right), tier (bits 2-3) "
                 "0 light, 1 medium, 2 heavy, 3 huge from the strength summed over the entity's knockbacks in one tick "
                 "(PROVISIONAL(knockback-tiers): edges 0.6, 1.2, 1.7); one entry per entity per tick",
    "staggered_action": "lq-377: a staggered entity's action; one-shot, arg = action | hand << 2: action (bits 0-1) 0 a throw spread wild "
                        "(pearl, snowball, egg, potion), 1 a crossbow shot spread wild, 2 a new draw refused (once per stagger); hand "
                        "(bit 2) 0 main, 1 off; one entry per entity per tick",
    "strike": "sent at the click of a queued strike (lq-344 S3a) to the attacker's trackers only, duration = the wind-up W, "
              "arg = variant | side << 3 (variant 0 plain, 1 crit, 2 sprint, 3 sweep, 4 guard_break, 6 smash; side bit 3 "
              "alternates per player with each queued strike); an instant mace smash sends it too, duration ONE_SHOT_TICKS, and so does a bare-hand punch at a living target "
              "(PROVISIONAL(bare-hand-strike-signal), lq-344 S3f; variant 0, 1 or 2; the attack is vanilla's, at the click; digging sends nothing). "
              "A cancelled strike (lq-344 S3c: feint, dodge, item switch, hit, stagger) repeats it with duration 0 and the strike's own "
              "arg, to the trackers and the attacker: the clip the arg binds is cut",
    "strike_land": "PROVISIONAL(strike-land-signal): sent at the landing of a strike (lq-344 S3a) to trackers and the attacker, "
                   "arg = variant | side << 3 (0 plain, 1 crit, 2 sprint, 3 sweep, 4 guard_break, 5 miss, 6 smash; side bit 3 "
                   "= the side of its strike); an instant smash and a bare-hand punch (lq-344 S3f) send it right after their attack, "
                   "duration ONE_SHOT_TICKS (1); a punch at nothing lands as a miss (5) on the attacker's own client one tick later",
    "release": "PROVISIONAL(release-signal): sent when an item use ends by release (lq-344 S3r) to the player's trackers; the "
               "player's own client delivers it locally; duration 1; arg 0 nothing happened (released early, or a riptide "
               "trident out of water and rain), 1 the item fired (trident thrown, arrow loosed, crossbow loaded, any other use), "
               "2 riptide; bit 4 'gone' (lq-344 S3t) is added to 1 when the item left the hand for good (a thrown trident of a "
               "player without infinite materials): 5 = survival throw, 1 = creative throw",
}
MAX_TICKS = {"strike_land": 40, "release": 40, "panic_press": 40, "knockback": 40, "staggered_action": 40}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name in NAMES:
        ticks = MAX_TICKS.get(name, 200)
        note = "max_ticks %d is a GUESS (lane call, batch 0 part C)" % ticks if ticks == 200 else "max_ticks %d is a GUESS" % ticks
        if name in NOTES:
            note = NOTES[name] + "; " + note
        obj = {
            "_note": note,
            "tell": name in TELLS,
            "hold": name in HOLDS,
            "cancels": ["gesture"] if name in TELLS else [],
            "max_ticks": ticks,
        }
        with open(os.path.join(OUT, name + ".json"), "w", newline="\n") as f:
            json.dump(obj, f, indent=2)
            f.write("\n")
    print("wrote", len(NAMES), "signals to", OUT)


if __name__ == "__main__":
    main()
