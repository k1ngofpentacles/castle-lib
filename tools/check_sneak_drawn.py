"""Canon T4 part B fix round 2: checks the sneak pose AS DRAWN against the Blender export, from a render-harness log.

  python -I tools/check_sneak_drawn.py HARNESS_LOG [--selftest]

The harness scenes (tools/gen_sneak_scenes.py) log `/castlelib anim layers` one tick before each still. The sneak line carries the clip tick and amount the
last drawn frame used and the part poses read after EVERY render hook (RigPose.captureDrawn: head, body, legs as drawn, then the hinge values). This
script samples the clip (canon/sneak_walk.json and sneak_base.json, linear between keys, exactly as SneakGait does), builds the figure from the clip rows
(the Python figure below is RigFigureMath.points / pose_sketch boxes_of), and compares:

  * the drawn channel values with the clip rows (root shifts and pitch, waist, hips, knee, ankle), within 1 deg / 0.1 px;
  * the drawn head pivot (the neck as the waist follow moved it) with the figure's neck in the body frame, within 0.3 px, and the drawn head angle;
  * the world angles of pelvis, trunk top, thigh, shin and foot from the DRAWN values with the figure's from the clip rows, within 3 deg.

Exit 0 when every line passes. `--selftest` runs the same checks on the round 1 numbers (the add writer's eased ankle 27.14, back shift -2.153): it must fail.
"""
import json
import math
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
CANON = os.path.join(HERE, "..", "src", "main", "resources", "assets", "castlelib", "rig", "canon")
DEG_TOL, PX_TOL, ANGLE_TOL = 1.0, 0.1, 3.0
HEAD_PX_TOL = 0.3
POSITION_PER_TICK = 4.0 * 0.06475770925110133

# ---- the clip, as SneakGait samples it ----

def _rows(path):
    d = json.load(open(path))
    keys = [(k["t"], {(r["joint"], r["axis"], r.get("side", "center")): r.get("deg", r.get("px", 0.0)) for r in k["rows"]}) for k in d["keys"]]
    return d["length"], d.get("loop"), keys

def clip_at(path, t):
    length, loop, keys = _rows(path)
    if loop == "loop":
        t = t % length
    for i in range(len(keys) - 1):
        t0, r0 = keys[i]
        t1, r1 = keys[i + 1]
        if t0 <= t <= t1:
            f = 0.0 if t1 == t0 else (t - t0) / (t1 - t0)
            return {k: r0[k] + f * (r1[k] - r0[k]) for k in r0}
    return dict(keys[-1][1])

def pose_rows(ticks, amount):
    walk = clip_at(os.path.join(CANON, "sneak_walk.json"), ticks)
    base = clip_at(os.path.join(CANON, "sneak_base.json"), 0.0)
    return {k: base[k] + amount * (walk[k] - base[k]) for k in walk}

# ---- the figure (pose_sketch boxes_of; rows in anatomical degrees / px) ----

def mm(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]

def T(x, y, z):
    return [[1, 0, 0, x], [0, 1, 0, y], [0, 0, 1, z], [0, 0, 0, 1]]

def RX(a):
    c, s = math.cos(a), math.sin(a)
    return [[1, 0, 0, 0], [0, c, -s, 0], [0, s, c, 0], [0, 0, 0, 1]]

def RY(a):
    c, s = math.cos(a), math.sin(a)
    return [[c, 0, s, 0], [0, 1, 0, 0], [-s, 0, c, 0], [0, 0, 0, 1]]

def hinge(hx, hy, hz, bx, bz=0.0, tw=0.0):
    bend = math.hypot(bx, bz)
    ux, uz = (bx / bend, bz / bend) if bend > 0 else (1.0, 0.0)
    cb, sb = math.cos(bend), math.sin(bend)
    k = 1 - cb
    r = [[cb + k * ux * ux, -sb * uz, k * ux * uz, 0], [sb * uz, cb, -sb * ux, 0], [k * ux * uz, sb * ux, cb + k * uz * uz, 0], [0, 0, 0, 1]]
    return mm(mm(mm(T(hx, hy, hz), r), RY(tw)), T(-hx, -hy, -hz))

def pt(m, x, y, z):
    return [m[i][0] * x + m[i][1] * y + m[i][2] * z + m[i][3] for i in range(3)]

SHARES = [(9.5, 0.41666667, 0.4, 0.16666667), (6.5, 0.33333333, 0.3, 0.33333333), (3.5, 0.25, 0.3, 0.5)]

def figure(v, with_root=True):
    """v: dict of the channel values in degrees / px: pitch, sx, sy, sz, waist, bend_z, twist, neck, hip, knee, ankle (anatomical, the clip's own)."""
    d = math.radians
    root = mm(mm(mm(T(-v["sx"], -v["sy"], -v["sz"]), T(0, 12, 0)), RX(d(v["pitch"]))), T(0, -12, 0)) if with_root else T(0, 0, 0)
    frame = root
    back = []
    for h, sx, sz, st in SHARES:
        back.append(frame)
        frame = mm(frame, hinge(0, h, 0, d(v["waist"]) * sx, d(v["bend_z"]) * sz, d(v["twist"]) * st))
    upper = frame
    head = mm(upper, RX(d(v["neck"])))
    leg = mm(root, mm(T(-1.9, 12, 0), RX(d(-v["hip"]))))
    shin = mm(leg, hinge(0, 6, 0, d(v["knee"])))
    foot = mm(shin, hinge(0, 10, 0, d(-v["ankle"])))
    return {"root": root, "back": back, "upper": upper, "head": head, "thigh": leg, "shin": shin, "foot": foot}

def axis_angle(m):
    """Angle of a part's local down axis from the vertical, degrees, positive = the lower end goes back (model +z)."""
    return math.degrees(math.atan2(m[2][1], m[1][1]))

def angles(f):
    return {"pelvis": axis_angle(f["back"][0]), "trunk_top": axis_angle(f["upper"]), "thigh": axis_angle(f["thigh"]), "shin": axis_angle(f["shin"]),
            "foot": axis_angle(f["foot"])}

def clip_values(rows):
    g = lambda j, a, s="center": rows[(j, a, s)]
    return {"pitch": g("root", "pitch"), "sx": g("root", "shift_x"), "sy": g("root", "shift_y"), "sz": g("root", "shift_z"),
            "waist": g("waist", "flexion"), "bend_z": -g("waist", "lateral_flexion_right"), "twist": g("waist", "rotation_right"), "neck": g("neck", "flexion"),
            "hip": g("hip", "flexion", "right"), "knee": g("knee", "flexion", "right"), "ankle": g("ankle", "dorsiflexion", "right")}

# ---- the log line ----

NUM = r"(-?\d+\.\d+)"
LINE = re.compile(r"sneak_walk \(canon.*?t=" + NUM + r" weight=" + NUM + r" amount=" + NUM + r" root=\[" + NUM + r" " + NUM + r" " + NUM + r" \| " + NUM + r" " + NUM + r" " + NUM + r"\]"
                  r".*?head=\[" + NUM + r" " + NUM + r" " + NUM + r" \| " + NUM + r" " + NUM + r"\] body=\[" + NUM + r" " + NUM + r" " + NUM + r" \| " + NUM + r" " + NUM + r"\]"
                  r" rleg=\[" + NUM + r" " + NUM + r" " + NUM + r" \| " + NUM + r" " + NUM + r"\] lleg=\[" + NUM + r" " + NUM + r" " + NUM + r" \| " + NUM + r" " + NUM + r"\]"
                  r" hinges_body=\[" + NUM + r" " + NUM + r" " + NUM + r" \] hinges_rleg=\[" + NUM + r" " + NUM + r" " + NUM + r" " + NUM + r" " + NUM + r" " + NUM + r" \]")

def parse(line):
    m = LINE.search(line)
    if not m:
        return None
    v = [float(x) for x in m.groups()]
    return {"t": v[0], "weight": v[1], "amount": v[2], "root": v[3:9], "head": v[9:14], "body": v[14:19], "rleg": v[19:24], "lleg": v[24:29],
            "hb": v[29:32], "hl": v[32:38]}

def check(rec, name):
    """Returns (rows of the report, failures)."""
    rows = pose_rows(rec["t"], rec["amount"])
    exp = clip_values(rows)
    drawn = {"pitch": rec["root"][4], "sx": rec["root"][0], "sy": rec["root"][1], "sz": rec["root"][2], "waist": rec["hb"][0], "bend_z": rec["hb"][1],
             "twist": rec["hb"][2], "neck": 0.0, "hip": -rec["rleg"][3], "knee": rec["hl"][0], "ankle": -rec["hl"][3]}
    out, bad = [], []
    def cmp(label, a, b, tol, unit):
        ok = abs(a - b) <= tol
        out.append("  %-26s drawn %9.3f  clip %9.3f  diff %7.3f %s %s" % (label, a, b, a - b, unit, "" if ok else "  <-- over %.2f" % tol))
        if not ok:
            bad.append("%s %s: drawn %.3f clip %.3f" % (name, label, a, b))
    cmp("root pitch", drawn["pitch"], exp["pitch"], DEG_TOL, "deg")
    cmp("root shift x", drawn["sx"], exp["sx"], PX_TOL, "px")
    cmp("root shift y", drawn["sy"], exp["sy"], PX_TOL, "px")
    cmp("root shift z", drawn["sz"], exp["sz"], PX_TOL, "px")
    cmp("waist flexion (body hinge)", drawn["waist"], exp["waist"], DEG_TOL, "deg")
    cmp("waist bend z (hinge slot 1)", drawn["bend_z"], exp["bend_z"], DEG_TOL, "deg")
    cmp("waist twist (hinge slot 2)", drawn["twist"], exp["twist"], DEG_TOL, "deg")
    cmp("right hip flexion", drawn["hip"], exp["hip"], DEG_TOL, "deg")
    cmp("left hip flexion", -rec["lleg"][3], rows[("hip", "flexion", "left")], DEG_TOL, "deg")
    cmp("right knee flexion", drawn["knee"], exp["knee"], DEG_TOL, "deg")
    cmp("right ankle dorsiflexion", drawn["ankle"], exp["ankle"], DEG_TOL, "deg")
    # world angles: figure from the DRAWN values against the figure from the clip rows
    dv = dict(drawn)
    dv["neck"] = rec["head"][3] - drawn["waist"]  # the drawn head angle in the body frame is waist + neck (look pitch 0 in the side scenes)
    ev = dict(exp)
    fa, fb = angles(figure(dv)), angles(figure(ev))
    for k in fa:
        cmp("world angle " + k, fa[k], fb[k], ANGLE_TOL, "deg")
    if abs(rec["head"][3] - (exp["neck"] + exp["waist"])) > 10.0:
        out.append("  (look pitch active: the head pivot and angle are not compared; the eye-on-the-neck bow moves the head origin with the look)")
        return out, bad
    # the drawn head pivot against the figure's neck in the body frame (no root: the part pivots are body-space, the root is a matrix on the stack)
    neck = pt(figure(ev, with_root=False)["head"], 0, 0, 0)
    cmp("head pivot y (body frame)", rec["head"][1], neck[1], HEAD_PX_TOL, "px")
    cmp("head pivot z (body frame)", rec["head"][2], neck[2], HEAD_PX_TOL, "px")
    cmp("head pivot x (body frame)", rec["head"][0], neck[0], HEAD_PX_TOL, "px")
    hd = math.degrees(math.atan2(figure(ev, with_root=False)["head"][2][1], figure(ev, with_root=False)["head"][1][1]))
    cmp("head angle (body frame)", rec["head"][3], hd, ANGLE_TOL, "deg")
    return out, bad

def selftest():
    # round 1's numbers at the base pose: the add writer's eased ankle (27.14 for 30) and back shift (-2.153 for -2.407)
    rec = {"t": 0.0, "weight": 1.0, "amount": 0.0, "root": [0, -1.71, -2.153, 0, 11.24, 0], "head": [0, 0.98, -3.98, -11.24, 0], "body": [0] * 5,
           "rleg": [-1.9, 12, 0, -33.94, 0.29], "lleg": [1.9, 12, 0, -33.94, -0.29], "hb": [33.97, 0, 0], "hl": [82.27, 0, 0, -27.14, 0, 0]}
    out, bad = check(rec, "selftest(round 1 numbers)")
    print("\n".join(out))
    if not bad:
        print("SELFTEST FAILED: the old numbers passed")
        return 1
    print("selftest ok: the round 1 numbers fail (%d checks)" % len(bad))
    return 0

def main(argv):
    if "--selftest" in argv:
        return selftest()
    text = open(argv[0], encoding="utf-8", errors="replace").read()
    recs = [r for r in (parse(l) for l in text.splitlines()) if r]
    if not recs:
        print("no sneak line with the drawn parts in", argv[0])
        return 2
    allbad = []
    for i, rec in enumerate(recs):
        out, bad = check(rec, "line %d (t=%.2f amount=%.2f)" % (i, rec["t"], rec["amount"]))
        print("line %d: clip tick %.2f amount %.2f weight %.2f" % (i, rec["t"], rec["amount"], rec["weight"]))
        print("\n".join(out))
        allbad += bad
    print("RESULT: %s (%d lines, %d checks over tolerance)" % ("PASS" if not allbad else "FAIL", len(recs), len(allbad)))
    return 0 if not allbad else 1

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
