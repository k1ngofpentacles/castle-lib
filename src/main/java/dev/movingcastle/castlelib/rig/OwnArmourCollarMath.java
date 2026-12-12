package dev.movingcastle.castlelib.rig;

/**
 * Own-view chestplate collar fill (brief castle-lib-own-armour-collar, DECIDED(own-armour-collar-fill), USER 2026-12-11 "close the notch").
 * Vanilla's iron and leather armour textures are transparent in the top rows of the body front, so looking down shows the shirt through the collar.
 * On the own view's copy of the texture, the transparent texels of those rows take the colour of the nearest opaque texel of the same face.
 * Pure (no client classes); works in place on NativeImage's ABGR ints. Passed: USER 2026-12-11 "Passes (Recommended)".
 * NOT VERIFIED: a modded chestplate whose texture does not follow vanilla's armour layout (body front at u 20..27, v 20..31 of 64x32); the rule
 * assumes that layout, so such a texture is filled where its own texels happen to lie there, or not at all.
 */
public final class OwnArmourCollarMath {
    private OwnArmourCollarMath() {}

    /** DECIDED(own-armour-collar-fill): the body front's rectangle at 64x32 (u 20..27, v 20..31); scaled by width/64 for larger textures. */
    public static final int FACE_U = 20, FACE_V = 20, FACE_W = 8, FACE_H = 12;
    /** DECIDED(own-armour-collar-fill): the filled rows are the top third of the face (v 20..23 at 64x32). */
    public static final int TOP_DIVISOR = 3;
    /** DECIDED(own-armour-collar-fill): a texel with alpha below this is filled. */
    public static final int ALPHA_BELOW = 128;

    private static int alpha(int abgr) {
        return abgr >>> 24;
    }

    /** Fills in place; returns the number of texels changed. A texture whose aspect is not 2:1 (or whose array is short) is left alone. */
    public static int fill(int[] abgr, int width, int height) {
        if (abgr == null || width < 64 || width % 64 != 0 || height * 2 != width || abgr.length < width * height) return 0;
        int s = width / 64;
        int u0 = FACE_U * s, v0 = FACE_V * s, w = FACE_W * s, h = FACE_H * s;
        int topRows = h / TOP_DIVISOR;
        int[] src = abgr.clone(); // sources are the ORIGINAL opaque texels, never a texel this call filled
        int changed = 0;
        for (int y = v0; y < v0 + topRows; y++) {
            for (int x = u0; x < u0 + w; x++) {
                if (alpha(abgr[y * width + x]) >= ALPHA_BELOW) continue;
                int best = -1, bestD = Integer.MAX_VALUE, bestY = -1, bestX = -1;
                // Breadth-first over a rectangle is the Manhattan distance; ties: the lower row (larger y) first, then the left.
                for (int sy = v0; sy < v0 + h; sy++) {
                    for (int sx = u0; sx < u0 + w; sx++) {
                        int c = src[sy * width + sx];
                        if (alpha(c) != 255) continue;
                        int d = Math.abs(sy - y) + Math.abs(sx - x);
                        if (d < bestD || (d == bestD && (sy > bestY || (sy == bestY && sx < bestX)))) {
                            bestD = d; best = c; bestY = sy; bestX = sx;
                        }
                    }
                }
                if (bestD == Integer.MAX_VALUE) return changed; // no opaque texel in the face: left alone (nothing was changed before either)
                abgr[y * width + x] = best;
                changed++;
            }
        }
        return changed;
    }
}
