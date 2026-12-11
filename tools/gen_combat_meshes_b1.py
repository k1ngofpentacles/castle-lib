"""Combat meshes stage B1: the vanilla five tool families, six tiers, as 3D item models (PROVISIONAL(combat-slice)).

Writes, from the passed set (docs/concepts/combat-meshes/set/, copied unchanged except the .mtl, rewritten the pack's way):
  assets/minecraft/models/item/<id>.json   neoforge:obj model with the family's slot placement
  assets/castlelib/models/item/combat/<id>.obj|.mtl, assets/castlelib/textures/item/combat/<id>.png
and adds the hold rows (item:minecraft:<id>) to assets/castlelib/rig/joints.json after the mace row (once).
iron_sword is stage A's; iron_axe was wired once its markers file existed.

Run from the module root:  py -3 -I tools/gen_combat_meshes_b1.py <set folder>
"""
import json, math, os, re, shutil, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources", "assets")
TIERS = ["wooden", "stone", "iron", "golden", "diamond", "netherite"]
FAMILIES = ["sword", "axe", "pickaxe", "shovel", "hoe"]
SKIP = {"iron_sword"}
# Stage B1b, PROVISIONAL(combat-meshes-tool-holds): the roll of each family about its haft (model y) on top of the sword's frame
# (rot_deg [-90,-80,90]: haft forward, model x = the edge side up, model z across). User decisions.md:809-812 (a held item hangs from the
# hand at the handle and swings with the arm) and the brief: the working part leads the swing, which at rest (arm forward, chop down) is
# down. Axe edge, pickaxe point, hoe blade: model x down (roll 180). Shovel: the blade's flat face down (roll -90). Sword: unchanged.
ROLL = {"sword": 0, "axe": 180, "pickaxe": 180, "hoe": 180, "shovel": -90}
BASE_ROT = (-90.0, -80.0, 90.0)


def _mm(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def _rx(a):
    c, s = math.cos(math.radians(a)), math.sin(math.radians(a))
    return [[1, 0, 0], [0, c, -s], [0, s, c]]


def _ry(a):
    c, s = math.cos(math.radians(a)), math.sin(math.radians(a))
    return [[c, 0, s], [0, 1, 0], [-s, 0, c]]


def _rz(a):
    c, s = math.cos(math.radians(a)), math.sin(math.radians(a))
    return [[c, -s, 0], [s, c, 0], [0, 0, 1]]


def rot_for(family):
    """Euler (x, y, z) degrees of Rz Ry Rx (JOML rotateZYX, as RigHolds.build) equal to the sword frame times a roll about model y."""
    if ROLL[family] == 0:
        return list(BASE_ROT)
    m = _mm(_rz(BASE_ROT[2]), _mm(_ry(BASE_ROT[1]), _mm(_rx(BASE_ROT[0]), [[1, 0, 0], [0, 1, 0], [0, 0, 1]])))
    m = _mm(m, _ry(ROLL[family]))
    b = -math.asin(max(-1.0, min(1.0, m[2][0])))   # R[2][0] = -sin(y)
    # R[2][0] = -sin y, R[2][1] = cos y sin x, R[2][2] = cos y cos x, R[1][0] = cos y sin z, R[0][0] = cos y cos z
    b = math.asin(-m[2][0])
    x = math.atan2(m[2][1], m[2][2])
    z = math.atan2(m[1][0], m[0][0])
    out = [round(math.degrees(t), 3) + 0.0 for t in (x, b, z)]
    chk = _mm(_rz(out[2]), _mm(_ry(out[1]), _rx(out[0])))
    assert all(abs(chk[i][j] - m[i][j]) < 1e-4 for i in range(3) for j in range(3)), (family, out)
    return out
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
        holds.append('    "item:minecraft:%s": { "bone": "hand", "grip_px": [0, %s, 0], "rot_deg": %s, "fist_px": [0, -2, 1.25], "handle": [0, 1, 0] }'
                     % (i, arr([grip_y - 8])[1:-1], arr(rot_for(f))))
    jp = os.path.join(RES, "castlelib/rig/joints.json")
    text = open(jp, encoding="utf-8").read()
    if '"item:minecraft:wooden_sword"' in text:
        missing = [h for h in holds if h.split('"')[1] not in text]
        for h in missing:  # a row added later (iron_axe): before the next row of the list, in tier order
            nxt = '    "item:minecraft:iron_pickaxe"'
            assert nxt in text
            text = text.replace(nxt, h + ",\n" + nxt, 1)
        # stage B1b: every row of the set takes its family's rot_deg (idempotent)
        changed = 0
        for i, f in items:
            pat = re.compile(r'("item:minecraft:%s": \{[^}]*?"rot_deg": )\[[^\]]*\]' % re.escape(i))
            new_text, n = pat.subn(lambda m: m.group(1) + arr(rot_for(f)), text, count=1)
            assert n == 1, i
            changed += new_text != text
            text = new_text
        note2 = ('"_combat_meshes_b1": "Combat meshes stage B1, PROVISIONAL(combat-slice): the vanilla sword, axe, pickaxe, shovel and hoe in six tiers, written by tools/gen_combat_meshes_b1.py. '
                 'Hold: the haft along the arm (model y forward), hung by the grip marker (grip_px y = marker y minus 8 in model px); stage B1b, PROVISIONAL(combat-meshes-tool-holds): the working part leads the swing, '
                 'so axe edge, pickaxe point and hoe blade (model x) point down and the shovel face (model z) points down at rest (ROLL in the generator); the sword keeps stage A\'s frame."')
        text, k = re.subn(r'"_combat_meshes_b1": "[^\n]*"', lambda m: note2, text, count=1)
        assert k == 1
        changed += 1
        if missing or changed:
            open(jp, "w", encoding="utf-8", newline="\n").write(text)
        print("joints.json already has the rows; %d added, %d rot_deg rewritten" % (len(missing), changed))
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
