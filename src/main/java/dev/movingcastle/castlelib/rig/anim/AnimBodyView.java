package dev.movingcastle.castlelib.rig.anim;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * lq-214 P2c: the body's own field of view as pure maths (JOML only, loads on any side). USER decisions.md:736: the player's own body
 * on their own screen is drawn through its own projection; the world and the aim keep the player's FOV.
 *
 * <ul>
 *   <li>{@link #mix}: {@code bodyFov = clamp(p + share * (natural - p), min, max)}, {@code p} the FOV option. Share 0 is the camera
 *   rule, {@code natural} 70 with share 1 is vanilla's fixed 70. Monotonic in {@code p} for {@code share <= 1}.</li>
 *   <li>{@link #toWorld}: the fishing line's way (vanilla {@code FishingHookRenderer.getPlayerHandPos}, NeoForge 21.1.265 sources
 *   :71-80, scales a first-person near-plane point by {@code 960 / fov}): a point in the body pass's view space becomes the
 *   point on the same screen position at the same view depth in the world pass, x and y scaled by
 *   {@code tan(world / 2) / tan(body / 2)}.</li>
 *   <li>{@link #limbFigure}: the own-limb figure, on screen over human-visible, in percent.</li>
 * </ul>
 *
 * <p>The numbers live in {@code assets/castlelib/rig/first_person.json}; the client reloader publishes them with {@link #configure}.
 * Until then the defaults are the placeholder. PROVISIONAL(fp-body-fov).
 */
public final class AnimBodyView {
    /** The FOV option's range (vanilla {@code OptionInstance} for FOV: 30 to 110). */
    public static final double OPTION_MIN = 30.0, OPTION_MAX = 110.0;
    /** Near plane of the hand pass (GameRenderer :985 area), blocks. */
    public static final double NEAR = 0.05;

    /**
     * The half-angles of a human's visual field in degrees. GUESS: textbook single-eye figures (about 60 up, 75 down, 95 to 100
     * temporal) recalled, not opened in this run; the Fable audit sources them. PROVISIONAL(fp-body-fov).
     */
    public record HumanField(double up, double down, double side, String tag, String source) {
        public static final HumanField PLACEHOLDER = new HumanField(60.0, 75.0, 100.0, "GUESS",
                "textbook visual-field figures (superior about 60, inferior about 70 to 75, temporal about 90 to 100 degrees; Traquair and Hecht and Schlaer as quoted by Wikipedia 'Visual field' and 'Human eye'), recalled, not opened here");
    }

    /** The numbers in force. */
    public record Config(double natural, double share, double min, double max, HumanField human) {
        /** PROVISIONAL(fp-body-fov): natural 70, share 1 is vanilla's fixed 70. */
        public static final Config DEFAULT = new Config(70.0, 1.0, 50.0, 110.0, HumanField.PLACEHOLDER);

        /** The body FOV for a FOV option, degrees. */
        public double bodyFov(double option) {
            return mix(option, natural, share, min, max);
        }

        /** The widest body FOV over the FOV option's range (the lint's worst case). */
        public double widest() {
            return bodyFov(OPTION_MAX);
        }
    }

    private static volatile Config config = Config.DEFAULT;

    /**
     * lq-379, PROVISIONAL(fp-body-fov): how the player's own arms are drawn on their own screen, a client option
     * ({@code own_body_view} in {@code castlelib-anim-client.toml}) the user can switch while the two looks are compared
     * (USER decisions.md:742). TODAY draws as before; C80 is the sheet-0 "C at 80"; SQUEEZE is the sheet's "A" ({@link AnimBodySqueeze}:
     * every vertex of the hand pass squeezed, the tip with it; lq-379 part b).
     */
    public enum OwnView {
        TODAY, C80, SQUEEZE;

        /** The value named by {@code s} (any case); anything else is TODAY. */
        public static OwnView parse(String s) {
            if (s != null) {
                for (OwnView v : values()) {
                    if (v.name().equalsIgnoreCase(s.trim())) return v;
                }
            }
            return TODAY;
        }
    }

    /** PROVISIONAL(fp-body-fov): C's fixed body view, degrees (cast-refresh README:94-98, "natural 80, share 1"). */
    public static final double C80_NATURAL = 80.0, C80_SHARE = 1.0;
    /**
     * PROVISIONAL(fp-body-fov), GUESS from the sketch (README:100-101, refresh.py FRAME_C = (0, 0, 3)): C's eye sits this many
     * model pixels (1/16 block) behind the game's camera, so the arms are set forward by that much.
     */
    public static final double C_EYE_BACK_PX = 3.0;
    /** Vanilla's hand anchor after {@code applyItemArmTransform} at equip 0 for the right arm (x mirrored for the left): view space, blocks. */
    public static final double HAND_X = 0.56, HAND_Y = -0.52, HAND_Z = -0.72;

    private static volatile OwnView ownView = OwnView.TODAY;

    private AnimBodyView() {
    }

    public static OwnView ownView() {
        return ownView;
    }

    /** Sets the view; the client wrapper {@code RigPose.setOwnBodyView} also refreshes the FOV listener. */
    public static void setOwnView(OwnView v) {
        ownView = v == null ? OwnView.TODAY : v;
    }

    /**
     * lq-379 (C at 80), the sketch's {@code K.on_screen(side, right, down, depth)} (core.py:366, bodyview.py {@code place}): the
     * view-space offset (blocks; x right, y up, camera looking along -z) that moves the hand's rest anchor to the screen place
     * {@code [right, down]} in halves of the picture's width and height from the middle, {@code depthPx} model pixels ahead of
     * the eye. {@code right} is positive toward the hand's own side, so {@code side} (+1 right arm, -1 left arm) mirrors it.
     * Written into {@code out} (3).
     */
    public static void handPlacementDelta(double right, double down, double depthPx, double bodyFov, double aspect, int side, double[] out) {
        double d = depthPx / 16.0, tan = Math.tan(Math.toRadians(bodyFov / 2));
        out[0] = side * right * tan * aspect * d - side * HAND_X;
        out[1] = -down * tan * d - HAND_Y;
        out[2] = -d - HAND_Z;
    }

    /** How far C sets the arms forward (view space, blocks): its eye sits {@link #C_EYE_BACK_PX} model pixels behind the camera. */
    public static double armsForwardBlocks() {
        return C_EYE_BACK_PX / 16.0;
    }

    /**
     * The body view's natural FOV, in the order of sources (lq-379): a mod's {@code RigPose.setBodyFov} override ({@code override}
     * {natural, share}, or null), else the {@code own_body_view} option (C80: a fixed 80), else the data file's.
     */
    public static double natural(double[] override, OwnView v, double dataNatural) {
        return override != null ? override[0] : v == OwnView.C80 ? C80_NATURAL : dataNatural;
    }

    /** The body view's share, same order of sources as {@link #natural}. */
    public static double share(double[] override, OwnView v, double dataShare) {
        return override != null ? override[1] : v == OwnView.C80 ? C80_SHARE : dataShare;
    }

    public static Config config() {
        return config;
    }

    /** Published by the client reloader; null restores the default. */
    public static void configure(Config c) {
        config = c == null ? Config.DEFAULT : c;
    }

    public static double mix(double option, double natural, double share, double min, double max) {
        return Math.max(min, Math.min(max, option + share * (natural - option)));
    }

    /** x and y of a view-space point (camera at the origin looking along -z) scaled so it sits on the same screen spot in a pass of FOV {@code worldFov}; z kept. */
    public static void toWorldView(double[] view, double bodyFov, double worldFov, double[] out) {
        double k = Math.tan(Math.toRadians(worldFov / 2)) / Math.tan(Math.toRadians(bodyFov / 2));
        out[0] = view[0] * k;
        out[1] = view[1] * k;
        out[2] = view[2];
    }

    /**
     * The client wrapper's maths. {@code p} is a point in the hand pass's pose-stack space (camera-relative, world axes, the view bob
     * and the hand sway in it: the stack starts at {@code R^-1} and takes {@code bobHurt}, {@code bobView} and the sway, then the
     * hand chain; GameRenderer :930-943, ItemInHandRenderer.renderHandsWithItems). {@code toView} is {@code R}, the camera rotation
     * (the matrix GameRenderer passes to the hand pass); {@code bob} is the bob matrix the world pass also puts into its projection
     * (GameRenderer :1246-1252). The hand pass draws {@code V = R p}; the world pass draws {@code W = Bob * R * (x - camera)}; the
     * world point on the same screen spot is {@code x - camera = R^-1 * Bob^-1 * scale(V)}.
     *
     * @return {@code out}: the offset from the camera in world axes
     */
    public static Vector3f toWorld(Vector3f p, Matrix4f toView, Matrix4f bob, double bodyFov, double worldFov, Vector3f out) {
        return toWorld(p, toView, bob, bodyFov, worldFov, false, out);
    }

    /**
     * As above; with {@code squeezed} (own_body_view squeeze, lq-379 part b) the point is first moved to where the squeeze draws it
     * ({@link AnimBodySqueeze#apply}), so an effect starts where the wand is drawn.
     */
    public static Vector3f toWorld(Vector3f p, Matrix4f toView, Matrix4f bob, double bodyFov, double worldFov, boolean squeezed, Vector3f out) {
        Vector3f v = toView.transformPosition(p, new Vector3f());
        double[] view = {v.x, v.y, v.z}, scaled = new double[3];
        if (squeezed) AnimBodySqueeze.apply(view);
        toWorldView(view, bodyFov, worldFov, scaled);
        Matrix4f inv = bob.invert(new Matrix4f());
        out.set((float) scaled[0], (float) scaled[1], (float) scaled[2]);
        inv.transformPosition(out);
        return toView.invert(new Matrix4f()).transformPosition(out);
    }

    /** Normalised device x and y of a view-space point for a vertical FOV; NaN when it is not in front of the near plane. */
    public static void ndc(double[] view, double fovDeg, double aspect, double[] out) {
        if (!(view[2] < -NEAR)) {
            out[0] = out[1] = Double.NaN;
            return;
        }
        double tan = Math.tan(Math.toRadians(fovDeg / 2));
        out[0] = view[0] / -view[2] / (tan * aspect);
        out[1] = view[1] / -view[2] / tan;
    }

    /** True when a view-space point lies inside the human visual field (the eye at the origin looking along -z). */
    public static boolean inHumanField(double[] view, HumanField h) {
        if (!(view[2] < 0)) return false;
        double horiz = Math.toDegrees(Math.atan2(Math.abs(view[0]), -view[2]));
        double vert = Math.toDegrees(Math.atan2(view[1], -view[2]));
        return horiz <= h.side() && vert <= h.up() && vert >= -h.down();
    }

    /**
     * The own-limb figure: of the sample points along a drawn arm that a human would see ({@link #inHumanField}), the percent that
     * are on screen through {@code bodyFov} at {@code aspect}. NaN when no point is in the human field. LANE reading of USER
     * decisions.md:736 ("preserves at least 50% of what a human fov would be in regards to their own limbs").
     */
    public static double limbFigure(double[][] points, double bodyFov, double aspect, HumanField h) {
        int human = 0, shown = 0;
        double[] n = new double[2];
        for (double[] p : points) {
            if (!inHumanField(p, h)) continue;
            human++;
            ndc(p, bodyFov, aspect, n);
            if (Math.abs(n[0]) <= 1 && Math.abs(n[1]) <= 1) shown++;
        }
        return human == 0 ? Double.NaN : 100.0 * shown / human;
    }
}
