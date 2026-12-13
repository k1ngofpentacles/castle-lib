"""Canon T4 part A: ships the Blender look-down lean as data (assets/castlelib/rig/canon/lean_standing.json).

  python -I tools/gen_canon_lean.py [--rig-blender <dir with clips/>]

Without --rig-blender the export is read from <workspace>/logs/rig-blender, where <workspace> is $MC_WORKSPACE if set, else the
first folder at or above the current directory (then above this script) that holds tools/render-harness.

Copies logs/rig-blender/clips/lean_cmu115.json (T6 round 3, USER decisions.md:1011-1013) as parsed and dumped, nothing retyped: keys at look
pitch 0/30/45/60/75/90 down (tick = pitch), linear between, held outside, and the canon source line. The shares of the lean (pelvis, lumbar,
thoracic) and the leg tilt and knee are the CMU Graphics Lab Motion Capture Database's, subject 115 (mocap.cs.cmu.edu); only the derived joint
rows are shipped, never the AMC/ASF files.
PROVISIONAL(anatomical-lean).
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "src", "main", "resources", "assets", "castlelib", "rig", "canon", "lean_standing.json")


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
    clip = json.load(open(os.path.join(src, "clips", "lean_cmu115.json"), encoding="utf8"))
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf8", newline="\n") as f:
        json.dump(clip, f, indent=1)
        f.write("\n")
    print("wrote", os.path.normpath(OUT), len(clip["keys"]), "keys")


if __name__ == "__main__":
    main()
