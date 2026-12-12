package dev.movingcastle.castlelib.rig.anim;

/**
 * The pure parts of the slice postures' live rows (head keys): which clip channel carries which key row, and how a blow's first arm segment starts from
 * the live arm. Common, no Minecraft class. The client half is {@code client/anim/SliceLive}.
 */
public final class SliceLiveMath {
    private SliceLiveMath() {
    }

    /** For each channel of {@code def}: the {@link HeadKeys} row it carries (a main-side channel of that joint and axis), or -1. */
    public static int[] rowMap(AnimClipDef def) {
        int[] out = new int[def.channelCount()];
        for (int c = 0; c < out.length; c++) {
            out[c] = def.side(c) == AnimSide.MAIN ? HeadKeys.rowOf(def.joint(c), def.axis(c)) : -1;
        }
        return out;
    }

    /** The ease curve of {@link AnimClipDef}'s segment as a 0..1 fraction; the curves the arm's ease can name (linear, in, out, in_out); step and smooth read as linear. */
    public static double easeFraction(AnimClipDef.Ease ease, double u) {
        u = Math.max(0, Math.min(1, u));
        return switch (ease) {
            case IN -> u * u;
            case OUT -> 1 - (1 - u) * (1 - u);
            case IN_OUT -> u * u * (3 - 2 * u);
            default -> u;
        };
    }

    /**
     * A blow's arm row with its start key taken from the live arm: {@code sampled} is the clip's own value at clip time {@code ct} (start key
     * {@code start} at 0, the contact key at {@code tContact} reached by {@code ease}); the result starts at {@code live} and meets the clip's own value
     * at the contact. Equal to the clip at and after the contact; equal to {@code live} at 0.
     */
    public static float blowRow(float sampled, float start, float live, double ct, double tContact, AnimClipDef.Ease ease) {
        if (!(ct < tContact) || tContact <= 0) return sampled;
        double f = easeFraction(ease, Math.max(0, ct) / tContact);
        return (float) (sampled + (live - start) * (1 - f));
    }
}
