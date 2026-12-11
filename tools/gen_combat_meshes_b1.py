"""Combat meshes stage B1: the vanilla five tool families, six tiers, as 3D item models (PROVISIONAL(combat-slice)).

Writes, from the passed set (docs/concepts/combat-meshes/set/, copied unchanged except the .mtl, rewritten the pack's way):
  assets/minecraft/models/item/<id>.json   neoforge:obj model with the family's slot placement
  assets/castlelib/models/item/combat/<id>.obj|.mtl, assets/castlelib/textures/item/combat/<id>.png
and adds the hold rows (item:minecraft:<id>) to assets/castlelib/rig/joints.json after the mace row (once).
iron_sword is stage A's; iron_axe was wired once its markers file existed.

Run from the module root:  py -3 -I tools/gen_combat_meshes_b1.py <set folder>
"""
import json, os, shutil, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources", "assets")
TIERS = ["wooden", "stone", "iron", "golden", "diamond", "netherite"]
FAMILIES = ["sword", "axe", "pickaxe", "shovel", "hoe"]
SKIP = {"iron_sword"}
# docs/concepts/combat-meshes/set.md "Slot placement per family"
GUI = {
    "sword": ([-14.43, -14.0, -46.78], [0.15, 0.15], 1.01),
    "axe": ([157.79, 20.7, -130.89], [-0.192, -0.962], 0.9065),
    "pickaxe": ([165.57, 14.0, -133.22], [-0.5, -0.5], 0.9933),
    "shovel": ([165.57, 14.0, -133.22], [-0.625, -0.625], 0.9767),
    "hoe": ([-135.57, -27.56, -128.23], [-0.1582, -0.7157], 0.9771),
}


def arr(v):
    return "[" + ", ".join(repr(float(x)) if not float(x).is_integer() else str(int(x)) for x in v) + "]"


def model_json(item, family):
    rot, sh, sc = GUI[family]
    d = [
        '{',
        '  "_about": "Combat meshes stage B1, PROVISIONAL(combat-slice): the game\'s %s draws our passed mesh (docs/concepts/combat-meshes/set/%s.obj, copied unchanged; the .mtl rewritten the pack\'s way), written by tools/gen_combat_meshes_b1.py. Slot: the %s family\'s display.gui of set.md. The hand has no display of its own: the hold table (rig/joints.json item:minecraft:%s) hangs it by its grip marker, in both views. Ground, frame and the first-person fallback are PROVISIONAL(combat-meshes-placements), as stage A\'s." ,' % (item, item, family, item),
        '  "loader": "neoforge:obj",',
        '  "model": "castlelib:models/item/combat/%s.obj",' % item,
        '  "flip_v": true,',
        '  "automatic_culling": false,',
        '  "textures": {',
        '    "%s": "castlelib:item/combat/%s",' % (item, item),
        '    "particle": "castlelib:item/combat/%s"' % item,
        '  },',
        '  "display": {',
        '    "gui": { "rotation": %s, "translation": [%s, %s, 0], "scale": [%s, %s, %s] },' % (arr(rot), sh[0], sh[1], sc, sc, sc),
        '    "ground": { "rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5] },',
        '    "fixed": { "rotation": [0, 180, 45], "translation": [0, 0, 0], "scale": [0.8, 0.8, 0.8] },',
        '    "firstperson_righthand": { "rotation": [0, -90, -20], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68] },',
        '    "firstperson_lefthand": { "rotation": [0, 90, 20], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68] },',
        '    "thirdperson_righthand": { "rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1] },',
        '    "thirdperson_lefthand": { "rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1] }',
        '  }',
        '}',
    ]
    return "\n".join(d).replace(' ,', ',') + "\n"


def main():
    src = sys.argv[1]
    items = []
    holds = []
    for t in TIERS:
        for f in FAMILIES:
            i = t + "_" + f
            if i in SKIP:
                continue
            items.append((i, f))
    for i, f in items:
        mk = json.load(open(os.path.join(src, i + ".markers.json")))
        grip_y = mk["markers"]["grip"][1]
        assert mk["markers"]["grip"][0] == 8 and mk["markers"]["grip"][2] == 8, i
        assert mk["family"] == f, i
        os.makedirs(os.path.join(RES, "castlelib/models/item/combat"), exist_ok=True)
        os.makedirs(os.path.join(RES, "castlelib/textures/item/combat"), exist_ok=True)
        shutil.copyfile(os.path.join(src, i + ".obj"), os.path.join(RES, "castlelib/models/item/combat", i + ".obj"))
        shutil.copyfile(os.path.join(src, i + ".png"), os.path.join(RES, "castlelib/textures/item/combat", i + ".png"))
        mtl = ("# %s: one material, the baked texture (rewritten the pack's way: the texture is the model json's \"%s\" entry)\n"
               "newmtl %s\nKa 1.000 1.000 1.000\nKd 1.000 1.000 1.000\nKs 0.000 0.000 0.000\nd 1.0\nillum 1\nmap_Kd #%s\n") % (i, i, i, i)
        open(os.path.join(RES, "castlelib/models/item/combat", i + ".mtl"), "w", newline="\n").write(mtl)
        open(os.path.join(RES, "minecraft/models/item", i + ".json"), "w", newline="\n").write(model_json(i, f))
        # hold: stage A's frame (blade line = model y toward the head), grip marker y minus the model centre
        holds.append('    "item:minecraft:%s": { "bone": "hand", "grip_px": [0, %s, 0], "rot_deg": [-90, -80, 90], "fist_px": [0, -2, 1.25], "handle": [0, 1, 0] }'
                     % (i, arr([grip_y - 8])[1:-1]))
    jp = os.path.join(RES, "castlelib/rig/joints.json")
    text = open(jp, encoding="utf-8").read()
    if '"item:minecraft:wooden_sword"' in text:
        missing = [h for h in holds if h.split('"')[1] not in text]
        for h in missing:  # a row added later (iron_axe): before the next row of the list, in tier order
            nxt = '    "item:minecraft:iron_pickaxe"'
            assert nxt in text
            text = text.replace(nxt, h + ",\n" + nxt, 1)
        if missing:
            open(jp, "w", encoding="utf-8", newline="\n").write(text)
        print("joints.json already has the rows; %d added" % len(missing))
    else:
        mace = '"item:minecraft:mace": { "bone": "hand", "grip_px": [0, -6, 0], "rot_deg": [-90, -80, 90], "fist_px": [0, -2, 1.25], "handle": [0, 1, 0] }'
        assert text.count(mace) == 1
        note = ('    "_combat_meshes_b1": "Combat meshes stage B1, PROVISIONAL(combat-slice): the vanilla sword, axe, pickaxe, shovel and hoe in wooden, stone, iron (no iron axe), golden, diamond, netherite, '
                'written by tools/gen_combat_meshes_b1.py. The stage A hold (blade line = the model y toward the head, the model x across toward the edge, hung by the grip marker: grip_px y = grip marker y minus 8 in model px), '
                'for every family: PROVISIONAL(combat-meshes-tool-holds), no record rules how an axe, pickaxe, shovel or hoe sits in the fist."')
        new = mace + ",\n" + note + ",\n" + ",\n".join(holds)
        open(jp, "w", encoding="utf-8", newline="\n").write(text.replace(mace, new))
        print("joints.json: %d rows added" % len(holds))
    print(len(items), "items:", " ".join(i for i, _ in items))


main()
