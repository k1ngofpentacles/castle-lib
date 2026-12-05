"""castlelib:combat.perfect_block (lq-406e part 3, USER decisions.md:845): a short bright metallic ring over a struck wood/iron
transient, mono, about 0.55 s, peak -2 dBFS. Our own synthesis, no third-party audio. PROVISIONAL(perfect-block-sparks).

Run with plain `python` (soundfile and numpy are user installs): python tools/gen_perfect_block_sound.py
Writes src/main/resources/assets/castlelib/sounds/combat/perfect_block.ogg
"""
import os

import numpy as np
import soundfile as sf

SR = 44100
LEN = 0.55
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources", "assets", "castlelib", "sounds", "combat", "perfect_block.ogg"))


def main():
    rng = np.random.default_rng(406)
    n = int(SR * LEN)
    t = np.arange(n) / SR
    out = np.zeros(n)

    # struck transient: a wood knock (low body, 150-230 Hz, 45 ms) plus an iron tick (filtered noise, 12 ms)
    knock = np.sin(2 * np.pi * (230 * np.exp(-t * 18) + 120) * t) * np.exp(-t / 0.028)
    noise = rng.standard_normal(n)
    noise = np.diff(noise, prepend=0.0)  # first difference: tilts the noise bright
    tick = noise * np.exp(-t / 0.004)
    out += 0.55 * knock + 0.30 * tick

    # the ring: inharmonic bar partials (a struck plate), bright, the upper ones dying first
    base = 1240.0
    partials = [(1.00, 1.00, 0.32), (2.76, 0.70, 0.20), (5.40, 0.50, 0.12), (8.93, 0.35, 0.07), (13.3, 0.18, 0.04)]
    ring = np.zeros(n)
    for ratio, amp, decay in partials:
        f = base * ratio
        if f > 18000:
            continue
        shimmer = 1.0 + 0.004 * np.sin(2 * np.pi * 5.5 * t + ratio)  # a hair of beating
        ring += amp * np.sin(2 * np.pi * f * shimmer * t + ratio) * np.exp(-t / decay)
    attack = np.minimum(1.0, t / 0.0015)
    out += 0.45 * ring * attack

    # end fade so there is no click
    fade = np.minimum(1.0, (LEN - t) / 0.05)
    out *= fade
    peak = np.max(np.abs(out))
    out *= (10 ** (-2.0 / 20.0)) / peak
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    sf.write(OUT, out.astype(np.float32), SR, format="OGG", subtype="VORBIS")
    print("wrote", OUT, "%.2f s, peak %.2f dBFS" % (n / SR, 20 * np.log10(np.max(np.abs(out)))))


if __name__ == "__main__":
    main()
