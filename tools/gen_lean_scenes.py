"""Canon T4 part A: the render-harness scene for the look-down lean stills and the sneaking own view (camera at the drawn eye).

  python -I tools/gen_lean_scenes.py [OUT.json]

Default output: <workspace>/tools/render-harness/scenes/castle_lib_lean.json, where <workspace> is $MC_WORKSPACE if set, else the first
folder at or above the current directory (then above this script) that holds tools/render-harness. Standing at look 30, 60, 75 and 90 down, side-on
and in the own view; sneaking at look 0, 55 and 90 in the own view (standing still), and walking at 55. Each scene logs `/castlelib anim layers`
one tick before the still: the lean line and the sneak line carry `eye_fn` (the eye the function gives, the camera's) beside `eye_drawn` (the eye the
drawn head gives), neck frame px (y up, z forward).
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SCENE = "castle_lib_lean.json"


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
    sys.exit("workspace not found: run from the workspace, set MC_WORKSPACE, or pass OUT.json")


def actions(pitch, wait, sneak=False, walk=False):
    a = [
        {"at": 1, "type": "player_skin", "skin": "wide/steve"},
        {"at": 1, "type": "fly", "on": False},
        {"at": 1, "type": "client_command", "value": "/castlelib anim bodyview c80"},
        {"at": 1, "type": "command", "value": "/tp @s 0.5 -60 0.5 0 %d" % pitch},
        {"at": 1, "type": "command", "value": "/kill @e[type=!player]"},
    ]
    if sneak:
        a.append({"at": 2, "type": "sneak_hold"})
    if walk:
        a.append({"at": 3, "type": "move_hold", "keys": ["forward"]})
    a.append({"at": wait - 1, "type": "client_command", "value": "/castlelib anim layers"})
    return a


def side(name, pitch, wait=40):
    return {"name": name, "camera": "third_front", "wait": wait, "player": {"yaw": 0, "pitch": pitch}, "actions": actions(pitch, wait),
            "camera_path": [{"at": 1, "pos": [-3.5, -59.0, 0.5], "look_at": "player", "fov": 50}]}


def own(name, pitch, wait=40, sneak=False, walk=False):
    return {"name": name, "camera": "first", "wait": wait, "player": {"yaw": 0, "pitch": pitch}, "actions": actions(pitch, wait, sneak, walk)}


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(workspace(), "tools", "render-harness", "scenes", SCENE)
    scenes = []
    for pitch in (30, 60, 75, 90):
        scenes.append(side("lean_side_%d" % pitch, pitch))
        scenes.append(own("lean_own_%d" % pitch, pitch))
    for pitch in (1, 55, 90):
        scenes.append(own("sneak_own_%d" % pitch, pitch, 40, sneak=True))
    scenes.append(own("sneak_walk_own_55_a", 55, 30, sneak=True, walk=True))
    scenes.append(own("sneak_walk_own_55_b", 55, 35, sneak=True, walk=True))
    json.dump({"comment": "canon T4 part A: the look-down lean (side and own view at 30, 60, 75, 90 down) and the sneaking own view at look 0, 55, 90",
               "fov_deg": 80, "scenes": scenes}, open(out, "w"), indent=1)
    print("wrote", out, len(scenes), "scenes")


main()
