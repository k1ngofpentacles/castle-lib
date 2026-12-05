"""Writes the eye-shine overlay textures for the world brain (lq-333 p2d).

Run from the module root: python -I tools/gen_eyeshine.py

Each texture has the size of the vanilla texture of the animal it is drawn over (wolf 64x32, fox 48x32) and is transparent
except the four pixels of the eye row. The pixel positions follow the vanilla layouts (read 2026-12-03): the pixels are our own,
nothing is copied from vanilla art. The layer draws it with RenderType.eyes, so it is full bright, like the spider's eyes.

PROVISIONAL(wb-t8): the colour is a yellow-green; the pupils are at full strength and the whites at a third of it.
"""
import os
import struct
import zlib

PUPIL = (205, 255, 60, 255)  # PROVISIONAL(wb-t8)
WHITE = (68, 85, 20, 255)  # a third of the pupil's brightness, PROVISIONAL(wb-t8)

# name: (width, height, [(x, y, colour)])
TEXTURES = {
    "wolf_eyeshine": (64, 32, [(4, 6, WHITE), (5, 6, PUPIL), (8, 6, PUPIL), (9, 6, WHITE)]),
    "fox_eyeshine": (48, 32, [(7, 14, PUPIL), (8, 14, WHITE), (13, 14, WHITE), (14, 14, PUPIL)]),
}

OUT = os.path.join("src", "main", "resources", "assets", "castlelib", "textures", "entity", "world_brain")


def png(width, height, pixels):
    """RGBA PNG bytes; pixels maps (x, y) to an (r, g, b, a) tuple, everything else is transparent."""
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        for x in range(width):
            raw.extend(pixels.get((x, y), (0, 0, 0, 0)))

    def chunk(kind, data):
        body = kind + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b""))


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, (w, h, px) in TEXTURES.items():
        path = os.path.join(OUT, name + ".png")
        with open(path, "wb") as f:
            f.write(png(w, h, {(x, y): c for x, y, c in px}))
        print("wrote", path, w, "x", h)


if __name__ == "__main__":
    main()
