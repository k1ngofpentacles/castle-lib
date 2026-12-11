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

    /** The parts whose faces the own-body draw filters. */
    public static boolean isTorsoPart(String zonePart) {
        return "body".equals(zonePart) || "jacket".equals(zonePart);
    }
}
