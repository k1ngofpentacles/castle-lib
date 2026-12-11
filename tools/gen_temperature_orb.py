"""Castle Lib temperature orb: writes the 16 layer textures (with alpha) into
src/main/resources/assets/castlelib/textures/gui/temperature_orb/.

Run from the module root:  python -I tools/gen_temperature_orb.py > logs/castle-lib-orb-textures.log
Drawings: tools/orb/orb_layers.js, rendered in headless Chrome; the page puts canvas.toDataURL() strings into the DOM
and this script reads them with --dump-dom (no screenshot, so alpha is kept). MIT, ours.
"""
import base64
import json
import pathlib
import re
import struct
import subprocess
import sys
import tempfile
import zlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
JS = ROOT / "tools" / "orb" / "orb_layers.js"
OUT = ROOT / "src/main/resources/assets/castlelib/textures/gui/temperature_orb"
CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"
NAMES = ["well", "halo", "halo_well", "shadow", "collar", "glass_mul", "glass_add", "inner", "shine", "bounce", "claw_shadow", "claws",
         "open_shadow", "rime", "collar_rime", "disc", "dot", "stone_dark",
         "moat", "light", "ember", "iris_glass", "iris_fibres", "blade", "rim_pits", "rim_open", "braid_strip", "iris_shadow", "tick"]


def read_png(data):
    """Tiny RGBA/8-bit PNG decoder for the checks: returns (w, h, rows of bytes)."""
    pos, idat, w = 8, b"", 0
    while pos < len(data):
        n, typ = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + n]
        if typ == b"IHDR":
            w, h, depth, ctype = struct.unpack(">IIBB", body[:10])
            assert depth == 8 and ctype == 6, "expected 8-bit RGBA"
        elif typ == b"IDAT":
            idat += body
        pos += 12 + n
    raw, bpp, stride, rows, prev = zlib.decompress(idat), 4, w * 4, [], bytearray(w * 4)
    for y in range(h):
        f, line = raw[y * (stride + 1)], bytearray(raw[y * (stride + 1) + 1:(y + 1) * (stride + 1)])
        for i in range(stride):
            a = line[i - bpp] if i >= bpp else 0
            b = prev[i]
            c = prev[i - bpp] if i >= bpp else 0
            if f == 1: line[i] = (line[i] + a) & 255
            elif f == 2: line[i] = (line[i] + b) & 255
            elif f == 3: line[i] = (line[i] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - c; pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[i] = (line[i] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append(line); prev = line
    return w, h, rows


def px(img, x, y):
    w, h, rows = img
    return tuple(rows[y][x * 4:x * 4 + 4])


def main():
    tmp = pathlib.Path(tempfile.mkdtemp(prefix="castle-orb-"))
    html = tmp / "page.html"
    html.write_text("<!doctype html><meta charset='utf-8'><pre id='out'></pre><script>%s</script>" % JS.read_text(encoding="utf-8"), encoding="utf-8")
    res = subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--dump-dom", "--virtual-time-budget=20000", html.as_uri()],
                         capture_output=True, text=True, timeout=120)
    m = re.search(r"<pre id=\"out\">(.*?)</pre>", res.stdout, re.S)
    if not m or not m.group(1).strip():
        print("FAILED: no layer data\n" + res.stderr[-1500:])
        return 1
    layers = json.loads(m.group(1).replace("&quot;", '"').replace("&amp;", "&"))
    OUT.mkdir(parents=True, exist_ok=True)
    for n in NAMES:
        url = layers[n + ".png"]
        data = base64.b64decode(url.split(",", 1)[1])
        (OUT / (n + ".png")).write_bytes(data)
        img = read_png(data)
        print("wrote %-16s %4d x %-4d %6d bytes" % (n + ".png", img[0], img[1], len(data)))
    chk = lambda n: read_png((OUT / (n + ".png")).read_bytes())
    halo, gm, ga = chk("halo"), chk("glass_mul"), chk("glass_add")
    print("check halo corners alpha:", [px(halo, x, y)[3] for x, y in ((0, 0), (87, 0), (0, 87), (87, 87))], "centre", px(halo, 44, 44))
    print("check glass_mul centre:", px(gm, 44, 44), "corner:", px(gm, 0, 0))
    print("check glass_add centre:", px(ga, 44, 44), "corner:", px(ga, 0, 0))
    print("check dot corner alpha:", px(chk("dot"), 0, 0)[3], "centre", px(chk("dot"), 16, 16))
    return 0


if __name__ == "__main__":
    sys.exit(main())
