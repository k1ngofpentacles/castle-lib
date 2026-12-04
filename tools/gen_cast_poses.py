"""Generates the cast pose files (kind "point") from the approved sketch docs/consults/cast-look-audit/batch1/cooling.json.

Run from the module root: python -I tools/gen_cast_poses.py
Key "joint.axis.side": deg  ->  row {joint, axis, side, deg}; right -> main, left -> off (a left-handed player mirrors);
a joint with no side (neck, waist) has no side field. "body" {yaw} is kept (part 2); a panel prop with "aim_at" gives "item": {"aim": true}; every pose is "mirror_yaw" (body yaw and unsided rotation rows flip for a left-handed player). Third person only (view "third").
Every joint and axis is checked against joints.json; an unknown name stops the run.
"""
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SKETCH = os.path.join(ROOT, "..", "..", "docs", "consults", "cast-look-audit", "batch1", "cooling.json")
JOINTS = os.path.join(ROOT, "src", "main", "resources", "assets", "castlelib", "rig", "joints.json")
OUT = os.path.join(ROOT, "src", "main", "resources", "assets", "castlelib", "rig", "poses", "cast")
NAMES = ["point_windup", "point_hold", "point_release"]
# twist chain A2 (user ruling T3): the head keeps the look through a trunk turn and pose neck rows are an offset on it, so the
# hold's neck row that cancelled its stance turn by hand (stance -32, neck +32) would now double: it is left out.
DROP = {"point_windup": {"neck.rotation_right"}, "point_hold": {"neck.rotation_right"}, "point_release": {"neck.rotation_right"}}
# lq-308 (USER card 2026-12-03 "Apply the leg fix", rig review open item b): the approved sketch's hold stands with the
# right foot 0.38 px up and its weight 2.42 px in front of the support (tools/rig/ground_lint.py). Legs only, solved on the
# rig's own forward kinematics (CALC, rig review results); the arms and hands stay as approved.
LEG_FIX = {"point_hold": {"hip.flexion.right": 31.2, "knee.flexion.right": 45.3,
                          "hip.flexion.left": -19.9, "knee.flexion.left": 18.5}}


def main():
    sketch = json.load(open(SKETCH, encoding="utf-8"))
    joints = json.load(open(JOINTS, encoding="utf-8"))["joints"]
    os.makedirs(OUT, exist_ok=True)
    for name, panel in zip(NAMES, sketch["panels"]):
        rows = []
        for key, deg in panel["pose"].items():
            if key in DROP.get(name, ()):
                continue
            deg = LEG_FIX.get(name, {}).get(key, deg)
            parts = key.split(".")
            joint, axis = parts[0], parts[1]
            side = parts[2] if len(parts) > 2 else None
            if joint not in joints:
                sys.exit("unknown joint " + joint)
            if axis not in [a["id"] for a in joints[joint]["axes"]]:
                sys.exit("joint %s has no axis %s" % (joint, axis))
            row = {"joint": joint, "axis": axis}
            if side:
                row["side"] = {"right": "main", "left": "off"}[side]
            row["deg"] = deg
            rows.append(row)
        missing = set(LEG_FIX.get(name, {})) - set(panel["pose"])
        if missing:
            sys.exit("LEG_FIX for %s names rows the sketch panel lacks: %s" % (name, ", ".join(sorted(missing))))
        doc = {"mode": "set", "view": "third", "channels": rows}
        path = os.path.join(OUT, name + ".json")
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            head = '{"mode": "set", "view": "third", "mirror_yaw": true,'
            yaw = panel.get("body", {}).get("yaw")
            if yaw is not None:
                head += ' "body": {"yaw": %s},' % json.dumps(yaw)
            if any(pr.get("aim_at") for pr in panel.get("props", [])):
                head += ' "item": {"aim": true},'
            f.write(head + '\n "channels": [\n')
            f.write(",\n".join("  " + json.dumps(r) for r in rows))
            f.write("\n ]}\n")
        print("wrote", path, len(rows), "rows")


main()
