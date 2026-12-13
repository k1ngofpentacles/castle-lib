"""Canon T4 part B: ships the Blender sneak walk as data (assets/castlelib/rig/canon/).

  python -I tools/gen_canon_sneak.py [--rig-blender <dir with clips/ and t5e-sneak-walk.json>]

Without --rig-blender the export is read from <workspace>/logs/rig-blender, where <workspace> is $MC_WORKSPACE if set, else the
first folder at or above the current directory (then above this script) that holds tools/render-harness.

Writes, from the Blender export and its numbers file, with nothing retyped:
  sneak_walk.json  the export as it came (keys, rows and the canon source line, byte for byte as parsed and dumped);
  sneak_base.json  the base pose the walk fades to at a stop: one key, the same rows. Legs, root and waist are the "base" block
                   of t5e-sneak-walk.json (the anatomical crouch as measured: hip, knee, ankle, pelvis tilt, waist, root shift);
                   the neck row holds the head level over that trunk (minus the root pitch and waist flexion, as the export does);
                   the arm rows are the walk's means (the sneak layer does not write arms).
PROVISIONAL(sneak-walk): the base values are the crouch measured from one subject; the gait is the export's.
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "src", "main", "resources", "assets", "castlelib", "rig", "canon")


def workspace():
    """$MC_WORKSPACE, else the first folder at or above the current directory (then above this script) that holds tools/render-harness."""
    env = os.environ.get("MC_WORKSPACE")
    if env:
        return env
    for start in (os.getcwd(), HERE):
        d = os.path.abspath(start)
        while True:
            if os.path.isdir(os.path.join(d, "tools", "render-harness")):
                return d
            parent = os.path.dirname(d)
            if parent == d:
                break
            d = parent
    sys.exit("workspace not found: run from the workspace, set MC_WORKSPACE, or pass --rig-blender <dir>")


def main():
    if "--rig-blender" in sys.argv:
        src = sys.argv[sys.argv.index("--rig-blender") + 1]
    else:
        src = os.path.join(workspace(), "logs", "rig-blender")
    clip = json.load(open(os.path.join(src, "clips", "sneak_walk.json"), encoding="utf8"))
    nums = json.load(open(os.path.join(src, "t5e-sneak-walk.json"), encoding="utf8"))
    base = nums["base"]
    shift = nums["root_shift_base_px"]
    arms = nums["ranges"]["right"]
    values = {
        ("root", "shift_x", None): 0.0,
        ("root", "shift_y", None): shift["shift_y"],
        ("root", "shift_z", None): shift["shift_z"],
        ("root", "yaw", None): 0.0,
        ("root", "pitch", None): base["root_pitch_deg"],
        ("root", "roll", None): 0.0,
        ("waist", "flexion", None): base["waist_deg"],
        ("waist", "lateral_flexion_right", None): 0.0,
        ("waist", "rotation_right", None): 0.0,
        ("neck", "flexion", None): -(base["root_pitch_deg"] + base["waist_deg"]),
        ("hip", "flexion", "right"): base["hip_flexion_deg"],
        ("hip", "flexion", "left"): base["hip_flexion_deg"],
        ("hip", "abduction", "right"): 0.0,
        ("hip", "abduction", "left"): 0.0,
        ("knee", "flexion", "right"): base["knee_flexion_deg"],
        ("knee", "flexion", "left"): base["knee_flexion_deg"],
        ("ankle", "dorsiflexion", "right"): base["ankle_dorsiflexion_deg"],
        ("ankle", "dorsiflexion", "left"): base["ankle_dorsiflexion_deg"],
        ("shoulder", "flexion", "right"): arms["shoulder"]["mean"],
        ("shoulder", "flexion", "left"): arms["shoulder"]["mean"],
        ("elbow", "flexion", "right"): arms["elbow"]["mean"],
        ("elbow", "flexion", "left"): arms["elbow"]["mean"],
    }
    rows = []
    for r in clip["keys"][0]["rows"]:
        k = (r["joint"], r["axis"], r.get("side"))
        if k not in values:
            raise SystemExit("no base value for row %r" % (k,))
        row = {kk: vv for kk, vv in r.items() if kk not in ("deg", "px")}
        row["px" if "px" in r else "deg"] = round(values[k], 6)
        rows.append(row)
    base_clip = {
        "format": 1, "layer": clip["layer"], "mode": clip["mode"], "length": 1.0, "loop": "hold", "view": clip["view"],
        "keys": [{"t": 0.0, "rows": rows}],
        "canon": {"source": "PROVISIONAL(sneak-walk): the base pose of the sneak walk, the anatomical crouch as measured (CMU 17_04 frames 184-216, "
                            "t5e-sneak-walk.json base block); neck holds the head level; arms are the walk means (not written by the layer). "
                            "Made by tools/gen_canon_sneak.py", "look_target": [], "parameters": {}},
        "root_pivot": clip["root_pivot"],
    }
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, "sneak_walk.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump(clip, f, indent=1)
        f.write("\n")
    with open(os.path.join(OUT, "sneak_base.json"), "w", encoding="utf8", newline="\n") as f:
        json.dump(base_clip, f, indent=1)
        f.write("\n")
    print("wrote sneak_walk.json (%d keys) and sneak_base.json (%d rows) to %s" % (len(clip["keys"]), len(rows), os.path.normpath(OUT)))


main()
