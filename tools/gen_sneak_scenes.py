"""Canon T4 part B: the render-harness scene for the sneak walk stills (side-on and own view).

  python -I tools/gen_sneak_scenes.py [OUT.json]

Default output: <workspace>/tools/render-harness/scenes/castle_lib_sneak_walk.json, where <workspace> is $MC_WORKSPACE if set, else the
first folder at or above the current directory (then above this script) that holds tools/render-harness. Each walking scene restarts at the same
spot, sneaks forward from tick 2 and logs `/castlelib anim layers` one tick before the still, so the clip tick of the still is read from the log.
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SCENE = "castle_lib_sneak_walk.json"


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


def actions(walk, wait, pitch=0):
    a = [
        {"at": 1, "type": "player_skin", "skin": "wide/steve"},
        {"at": 1, "type": "fly", "on": False},
        {"at": 1, "type": "client_command", "value": "/castlelib anim bodyview c80"},
        {"at": 1, "type": "command", "value": "/tp @s 0.5 -60 0.5 0 %d" % pitch},
        {"at": 1, "type": "command", "value": "/kill @e[type=!player]"},
        {"at": 2, "type": "sneak_hold"},
    ]
    if walk:
        a.append({"at": 3, "type": "move_hold", "keys": ["forward"]})
    a.append({"at": wait - 1, "type": "client_command", "value": "/castlelib anim layers"})
    return a


def side(name, walk, wait):
    return {"name": name, "camera": "third_front", "wait": wait, "player": {"yaw": 0, "pitch": 0}, "actions": actions(walk, wait),
            "camera_path": [{"at": 1, "pos": [-3.5, -59.0, 0.5 + (0.065 * wait if walk else 0)], "look_at": "player", "fov": 50}]}


def own(name, walk, wait):
    return {"name": name, "camera": "first", "wait": wait, "player": {"yaw": 0, "pitch": 55}, "actions": actions(walk, wait, 55)}


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(workspace(), "tools", "render-harness", "scenes", SCENE)
    scenes = [side("side_still", False, 40)]
    for i, w in enumerate((26, 30, 33, 37)):
        scenes.append(side("side_walk_%d" % i, True, w))
    scenes.append(own("own_still", False, 40))
    scenes.append(own("own_walk_0", True, 30))
    scenes.append(own("own_walk_1", True, 35))
    json.dump({"comment": "canon T4 part B (sneak walk): side-on and own view, standing still and walking, sneaking", "fov_deg": 80, "scenes": scenes},
              open(out, "w"), indent=1)
    print("wrote", out, len(scenes), "scenes")


main()
