package dev.movingcastle.castlelib.client.rig;

import net.minecraft.core.Direction;

/**
 * lq-440 part D, PROVISIONAL(own-body-look-down), trimmed by the one-pass own body (brief castle-lib-one-pass part 1, PROVISIONAL(one-pass-own-body)):
 * the pure half of the own-body draw ({@link OwnBodyDraw}). The hand-pass frame ({@code frame}, {@code frameBack}), the 2 px set-back
 * ({@code EYE_BACK_PX}), the torso-edge view bound ({@code maybeInView}) and the posed-arm switch are gone: the body is drawn in the world pass from
 * where it is, and the camera sits at the face ({@link dev.movingcastle.castlelib.rig.RigHeadEye}). What stays is the torso face filter.
 */
public final class OwnBodyMath {
    /** Blocks per model pixel on the player: 1/16 block, times the player renderer's 0.9375 scale. */
    public static final double BLOCKS_PER_PX = 0.9375 / 16.0;

    private OwnBodyMath() {
    }

    /**
     * lq-440 D1c, PROVISIONAL(own-body-look-down): the faces of the torso and jacket cubes that the own-body draw leaves out. They are the ones
     * only an eye inside the torso's footprint could see: the top (vanilla's DOWN polygon, the one at the cube's minimum y, which is the visible
     * top: the model is drawn flipped), the bottom, the back and both sides. Entity skin render types do not cull back faces (entityCutoutNoCull),
     * so a face seen from its inside would be drawn as a wall inside the body; only the front stays. With the eye at the face (no set-back) the eye is
     * outside the footprint up to a look 60 down; past that (the lean) it is unmeasured, so the filter stays (PROVISIONAL, to be shot).
     */
    public static final java.util.Set<Direction> OWN_VIEW_DROPPED = java.util.Collections.unmodifiableSet(
            java.util.EnumSet.of(Direction.DOWN, Direction.UP, Direction.SOUTH, Direction.EAST, Direction.WEST));

    /** The faces a cube of part {@code zonePart} draws: all of {@code faces}, or without {@link #OWN_VIEW_DROPPED} for the torso and jacket while the own body is drawn. */
    public static java.util.Set<Direction> facesFor(java.util.Set<Direction> faces, boolean ownBodyDrawing, String zonePart) {
        if (!ownBodyDrawing || !isTorsoPart(zonePart)) return faces;
        java.util.EnumSet<Direction> out = java.util.EnumSet.noneOf(Direction.class);
        out.addAll(faces);
        out.removeAll(OWN_VIEW_DROPPED);
        return out;
    }

    /**
     * DECIDED(own-armour-grow-cap), USER 2026-12-11 "Thinner on your own body (Recommended)", passed "Passes, and close the notch" (docs/agents/notes/castle-lib-own-armour-account.md,
     * proposal E): the most a torso cube of the OWN body grows (px). The chestplate's outer model grows 1.0, which puts the eye behind its front plane
     * at a look 45 down and steeper, and the eye then sees that face from inside, cut by the near plane (the bar). Capped at 0.6 the front plane lies
     * 0.23 px ahead of the eye (0.21 at 45) and 0.1 px ahead of the leggings' belt (grow 0.5), so the two do not fight. Skin (0), the jacket (0.25)
     * and the leggings (0.5) are unchanged; others see the armour at its own grow.
     */
    public static final float OWN_VIEW_GROW_CAP = 0.6F;

    /** A torso twin's grow for the own-body draw: {@code grow} capped at {@link #OWN_VIEW_GROW_CAP}. */
    public static float ownViewGrow(float grow) {
        return Math.min(grow, OWN_VIEW_GROW_CAP);
    }

    /** The parts whose faces the own-body draw filters. */
    public static boolean isTorsoPart(String zonePart) {
        return "body".equals(zonePart) || "jacket".equals(zonePart);
    }
}
