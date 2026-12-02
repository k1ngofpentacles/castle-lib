"""Castle Lib Otherside silver ores (lq-21): the two 16x16 silver-fleck overlays, drawn with the art kit.

Run from anywhere: python -I mods/castle-lib/tools/gen_silver_ore_art.py
Then: python -I tools/art-style/lint.py <the two pngs>

The object: silver veins in dark sculk rock. Small lumps and threads of native silver set into the stone, each lump
rounded by the kit's shading so its flecks catch the light top-left and fall into a cool dark rim bottom-right. The
overlay is transparent except the silver; the stone under it is Deeper Darker's own texture by reference (no pixel of
Deeper Darker or The Silver Age is copied, sampled or composited here). Two overlays: sculk stone is cyan-dark, so its
silver runs a little warmer ('foil'); gloomslate is brown-dark, so its silver runs cooler ('quicksilver') for contrast.
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
WS = os.path.normpath(os.path.join(HERE, "..", "..", ".."))
sys.path.insert(0, os.path.join(WS, "tools", "art-style"))
from artkit import Sprite  # noqa: E402

OUT = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources", "assets", "castlelib", "textures", "block"))

# Five veins per stone, laid differently so the two blocks do not read as one texture recoloured.
SCULK = [
    '................',
    '..ss............',
    '.ssss.......ss..',
    '..sss......ssss.',
    '...s.......sss..',
    '................',
    '.....sss........',
    '....sssss.......',
    '.....ssss.......',
    '......s.........',
    '...........ss...',
    '..ss......ssss..',
    '.ssss......sss..',
    '.sss............',
    '................',
    '................',
]
GLOOM = [
    '................',
    '.......ss.......',
    '......ssss......',
    '.......sss......',
    '.ss.............',
    'ssss........sss.',
    '.sss.......ssss.',
    '...........sss..',
    '.....ss.........',
    '....ssss........',
    '....sss.........',
    '..........sss...',
    '.........sssss..',
    '..ss......ss....',
    '.sss............',
    '................',
]

os.makedirs(OUT, exist_ok=True)
for name, rows, mat, seed in (("sculk_stone_silver_ore_overlay", SCULK, "foil", 21),
                              ("gloomslate_silver_ore_overlay", GLOOM, "quicksilver", 22)):
    Sprite(rows, {"s": mat}, seed=seed).save(os.path.join(OUT, name + ".png"))
    print("wrote", name)
