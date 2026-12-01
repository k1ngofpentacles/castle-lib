package dev.movingcastle.castlelib.background;

/**
 * The maths of a research tab's background drawn as one clamped window (no client imports, so tests can call it on the
 * server).
 *
 * <p>The host draws every tab background by wrapping a 256 GUI px window, which shows non-seamless art as a quilt.
 * Thaumcraft 4 showed one window of the texture and mapped the clamped map position over the rest of the texture. This
 * class is that mapping, per axis, with the texture as a unit square.
 *
 * <p>Watch item: the host's {@code renderBackgroundLayers} / {@code blitLegacyBackground} (see the mixin) on every
 * Thaumaturge update.
 */
public final class ResearchBackdrop {
    /** The texture spans this many pose units at least (zoom 1: 512 GUI px). */
    public static final int MIN_SPAN = 512;

    private ResearchBackdrop() {
    }

    /** The window's size as a fraction of the texture: {@code rect / max(512, w, h)}, so the aspect is kept. Always in (0, 1]. */
    public static float span(int rect, int w, int h) {
        return rect / (float) Math.max(MIN_SPAN, Math.max(w, h));
    }

    /**
     * The pan position in 0..1: {@code loc} clamped between the host's own clamp ends {@code (int)(min * zoom)} and
     * {@code (int)(max * zoom - 1)}; 0.5 when the range is empty (the whole tab fits).
     */
    public static float pan(int loc, int boundsMin, int boundsMax, float zoom) {
        int lo = (int) (boundsMin * zoom);
        int hi = (int) (boundsMax * zoom - 1.0F);
        if (hi <= lo) {
            return 0.5F;
        }
        float t = (loc - lo) / (float) (hi - lo);
        return t < 0.0F ? 0.0F : Math.min(t, 1.0F);
    }

    /** The window's start: {@code t * (1 - span)}, so {@code start >= 0} and {@code start + span <= 1}. */
    public static float start(float t, float span) {
        return t * (1.0F - span);
    }
}
