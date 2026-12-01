"""Castle Lib electrum sprites (look variant B): ORIGINAL pixels drawn with the art kit (tools/art-style/artkit.py).

UNUSED (lq-20: the user chose the tinted iron look). Parked; not part of the build.
Run: python -I mods/castle-lib/tools/unused/electrum-sprites/gen_electrum_sprites.py (writes ./out/)
Material 'electrum' (artkit): marigold outline/shadows/base, pale lights, blue-silver highlight.
  - ingot: a bar seen three-quarter, a lit top face (a) over a front face (b), light from the top left.
  - nugget: a small rounded lump, three-quarter.
  - block: 16x16 storage face drawn by hand with the same habits: bevelled frame (lit top-left, dark bottom-right,
    grain on the frame so it is not one colour), a plate seam cross, rivets.
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", "..", "..", "..", ".."))
sys.path.insert(0, os.path.join(ROOT, "tools", "art-style"))
from artkit import Sprite, tone, _noise  # noqa: E402
from pngio import write_png  # noqa: E402

TEX = os.path.join(HERE, "out")  # UNUSED: writes beside itself, never into the jar resources

INGOT = [
    "................",
    "................",
    "................",
    "................",
    "....aaaaaaaa....",
    "...aaaaaaaaaa...",
    "..aaaaaaaaaaaa..",
    ".aaaaaaaaaaaaaa.",
    ".bbbbbbbbbbbbbb.",
    ".bbbbbbbbbbbbbb.",
    ".bbbbbbbbbbbbbb.",
    "..bbbbbbbbbbbb..",
    "................",
    "................",
    "................",
    "................",
]
NUGGET = [
    "................",
    "................",
    "................",
    "................",
    "................",
    "......aaa.......",
    ".....aaaaaa.....",
    "....aaaaaaaa....",
    "...aaaaaaaaaa...",
    "...aaaaaaaaaa...",
    "....aaaaaaaa....",
    ".....aaaaaa.....",
    "................",
    "................",
    "................",
    "................",
]


def save_item(name, rows, seed):
    s = Sprite(rows, {"a": "electrum", "b": "electrum"}, seed=seed, grain=0.22)
    s.save(os.path.join(TEX, "item", name + ".png"))


def block():
    px = []
    for y in range(16):
        for x in range(16):
            n = _noise(x, y, 11)
            i = 3
            edge = min(x, y, 15 - x, 15 - y)
            if edge == 0:
                lit = (x == 0 or y == 0) and not (x == 15 or y == 15)
                i = (4 if n > 0.35 else 3) if lit else (1 if n > 0.4 else 2)
            elif edge == 1:
                lit = x == 1 or y == 1
                i = (4 if n > 0.2 else 3) if lit and not (x == 14 or y == 14) else (2 if n > 0.3 else 3)
                if x == 14 or y == 14:
                    i = 2
            else:
                i = 3 + (1 if n > 0.82 else -1 if n < 0.16 else 0)
            px.append(tone("electrum", i))
    # plate seams: a cross (groove then lit lip), broken so it reads as four plates
    for x in range(2, 14):
        if x not in (7, 8):
            px[7 * 16 + x] = tone("electrum", 1)
            px[8 * 16 + x] = tone("electrum", 4)
    for y in range(2, 14):
        if y not in (7, 8):
            px[y * 16 + 7] = tone("electrum", 1)
            px[y * 16 + 8] = tone("electrum", 4)
    # rivets on each plate: dark pit with a cool highlight beside it
    for cx, cy in ((3, 3), (12, 3), (3, 12), (12, 12)):
        px[cy * 16 + cx] = tone("electrum", 1)
        px[(cy - 1) * 16 + cx - 1] = tone("electrum", 5)
    # a cool glint on the upper-left plate
    px[4 * 16 + 5] = tone("electrum", 5)
    px[5 * 16 + 4] = tone("electrum", 5)
    write_png(os.path.join(TEX, "block", "electrum_block.png"), 16, 16, px)


for d in ("item", "block"):
    os.makedirs(os.path.join(TEX, d), exist_ok=True)
save_item("electrum_ingot", INGOT, 3)
save_item("electrum_nugget", NUGGET, 5)
block()
print("electrum sprites written to", TEX)
