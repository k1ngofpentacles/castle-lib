package dev.movingcastle.castlelib.rig.math;

/**
 * 0.8.11 (lq-310 refined): the capped forearm twist. A twist joint stores its whole value P on its twist hinge (the
 * wrist); the mesh that is drawn takes the part within +-cap on the cap hinge (the elbow, spread over its twist span) and
 * the rest on the twist hinge. Twists about one long axis commute, so the far piece's frame does not change.
 * Pure maths (no Minecraft imports): checkable offline.
 */
public final class RigTwistSplit {
    /**
     * Render-harness hook: a cap in degrees replacing the table's, NaN = the table's. Read at every use, never copied into
     * another static (render-harness SKILL.md, "Live pose tuning").
     */
    public static final float[] CAP_OVERRIDE_DEG = {Float.NaN};

    private RigTwistSplit() {
    }

    /** The cap in radians in force: the override when set, else {@code tableDeg}. */
    public static float capRad(float tableDeg) {
        float o = CAP_OVERRIDE_DEG[0];
        return (float) Math.toRadians(Float.isNaN(o) ? tableDeg : o);
    }

    /**
     * Splits the twist slot of hinge {@code twistHinge} in {@code triples} (bend_x, bend_z, twist per hinge): the part
     * within +-{@code capRad} moves to {@code capHinge}'s twist slot (added to what is there), the rest stays.
     * The cap is symmetric, so the side's sign does not matter.
     */
    public static void split(float[] triples, int twistHinge, int capHinge, float capRad) {
        float p = triples[twistHinge * 3 + 2];
        float e = Math.max(-capRad, Math.min(capRad, p));
        triples[capHinge * 3 + 2] += e;
        triples[twistHinge * 3 + 2] = p - e;
    }
}
