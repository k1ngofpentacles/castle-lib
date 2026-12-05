package dev.movingcastle.castlelib.rig;

import dev.movingcastle.castlelib.rig.anim.CanonClip;

/**
 * Canon T4 part B (USER decisions.md:993, :994, :999), PROVISIONAL(sneak-walk): the sneak walk as data. The Blender export
 * ({@code canon/sneak_walk.json}: a 14 tick loop, measured bob, 0.4 px contact slide, anatomical crouch as its base) and the base pose it settles
 * to at a stop ({@code canon/sneak_base.json}, made from the export's own numbers by {@code tools/gen_canon_sneak.py}). Pure, common, no
 * Minecraft class: the client layer ({@code client.anim.SneakWalk}) reads the rows from here, tests read them here.
 *
 * <p>The clip is phased by the game's walk animation: the walk position advances {@link #POSITION_PER_TICK} per tick at the sneak speed (vanilla's
 * {@code min(4 * blocks per tick, 1)}), and the clip was solved so the stance foot moves back at that ground speed, so clip ticks =
 * position / {@link #POSITION_PER_TICK}. The amount (0 = the base pose, 1 = the clip) follows the walk speed ({@code WalkAnimationState.speed}) over
 * the same figure. Pose = base + amount * (clip - base), per channel.
 */
public final class SneakGait {
    public static final String WALK_CLIP = "sneak_walk", BASE_CLIP = "sneak_base";
    /**
     * The sneak speed the clip was solved for, blocks per tick: {@code sneak_walk.json} canon source, notes T5e ("0.3 x 0.98 x 0.1 / (1 - 0.546)",
     * 0.06476). PROVISIONAL(sneak-walk): derived from vanilla's attributes by the Blender builder, not read from the game at run time.
     */
    public static final double SNEAK_BLOCKS_PER_TICK = 0.06475770925110133;
    /** The walk animation's position advance per tick at {@link #SNEAK_BLOCKS_PER_TICK}: {@code LivingEntity.calculateEntityAnimation} (distance x4, capped 1). */
    public static final double POSITION_PER_TICK = 4.0 * SNEAK_BLOCKS_PER_TICK;

    private static volatile SneakGait instance;

    private final CanonClip walk, base;
    private final int[] baseOf;
    /** Channel of the root pitch and of the waist flexion in the walk clip (the trunk's forward tilt: the arms are turned back by their sum). */
    private final int rootPitch, waistFlexion, rootShiftY, rootShiftZ, rootShiftX, rootYaw, rootRoll, waistLateral, waistRotation, neckFlexion;

    private SneakGait(CanonClip walk, CanonClip base) {
        this.walk = walk;
        this.base = base;
        int n = walk.def().channelCount();
        baseOf = new int[n];
        for (int c = 0; c < n; c++) {
            String side = dev.movingcastle.castlelib.rig.anim.AnimSide.name(walk.def().side(c));
            baseOf[c] = base.channel(walk.def().joint(c), walk.def().axis(c), side);
            if (baseOf[c] < 0) throw new IllegalStateException(BASE_CLIP + " has no row for " + walk.def().joint(c) + " " + walk.def().axis(c) + " " + side);
        }
        rootPitch = walk.channel("root", "pitch", "center");
        waistFlexion = walk.channel("waist", "flexion", "center");
        rootShiftY = walk.channel("root", "shift_y", "center");
        rootShiftZ = walk.channel("root", "shift_z", "center");
        neckFlexion = walk.channel("neck", "flexion", "center");
        rootShiftX = walk.channel("root", "shift_x", "center");
        rootYaw = walk.channel("root", "yaw", "center");
        rootRoll = walk.channel("root", "roll", "center");
        waistLateral = walk.channel("waist", "lateral_flexion_right", "center");
        waistRotation = walk.channel("waist", "rotation_right", "center");
        if (rootPitch < 0 || waistFlexion < 0 || rootShiftY < 0 || rootShiftZ < 0 || neckFlexion < 0 || rootShiftX < 0 || rootYaw < 0 || rootRoll < 0
                || waistLateral < 0 || waistRotation < 0) {
            throw new IllegalStateException(WALK_CLIP + " lacks a root, waist or neck row the eye reads");
        }
    }

    /** Channels the sneaking eye reads (canon T4 part A, the camera at the drawn eye): the root's shifts and the neck row. */
    public int rootShiftYChannel() {
        return rootShiftY;
    }

    public int rootShiftZChannel() {
        return rootShiftZ;
    }

    public int rootShiftXChannel() {
        return rootShiftX;
    }

    public int waistLateralChannel() {
        return waistLateral;
    }

    public int waistRotationChannel() {
        return waistRotation;
    }

    public int rootYawChannel() {
        return rootYaw;
    }

    public int rootRollChannel() {
        return rootRoll;
    }

    public int neckFlexionChannel() {
        return neckFlexion;
    }

    /**
     * The loaded gait (parsed on first use, from the jar), or null when the canon files are missing or broken: one WARN, remembered, never retried.
     * Callers fall back to vanilla's sneak (no layer, the standing eye).
     */
    public static SneakGait get() {
        SneakGait g = instance;
        if (g == null && !failed) {
            synchronized (SneakGait.class) {
                g = instance;
                if (g == null && !failed) {
                    g = tryLoad(WALK_CLIP, BASE_CLIP);
                    if (g == null) failed = true;
                    else instance = g;
                }
            }
        }
        return g;
    }

    private static volatile boolean failed;

    /** A gait from the named canon clips, or null (one WARN) when either is missing or lacks a row. Does not touch the cached instance (tests). */
    public static SneakGait tryLoad(String walkName, String baseName) {
        CanonClip w = CanonClip.tryBundled(walkName), b = CanonClip.tryBundled(baseName);
        if (w == null || b == null) return null;
        try {
            return new SneakGait(w, b);
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger("castlelib").warn("[castlelib] sneak gait '{}'/'{}' is unusable ({}); vanilla sneak stays", walkName, baseName, e.getMessage());
            return null;
        }
    }

    public CanonClip walk() {
        return walk;
    }

    public CanonClip base() {
        return base;
    }

    public int channels() {
        return walk.def().channelCount();
    }

    public double length() {
        return walk.def().length();
    }

    public int rootPitchChannel() {
        return rootPitch;
    }

    public int waistFlexionChannel() {
        return waistFlexion;
    }

    /** Clip time (ticks, wrapped into the loop) for a walk animation position. */
    public double phaseTicks(double position) {
        double len = length();
        double t = (position / POSITION_PER_TICK) % len;
        return t < 0 ? t + len : t;
    }

    /** 0..1 from the walk animation speed: 0 at a stop (the base pose), 1 at the sneak speed or faster, a smoothstep between. */
    public static double amount(double speed) {
        double x = speed / POSITION_PER_TICK;
        double c = x < 0 ? 0 : x > 1 ? 1 : x;
        return c * c * (3 - 2 * c);
    }

    /** The base pose's value for walk channel {@code c}. */
    public float baseValue(int c) {
        return base.value(baseOf[c], 0);
    }

    /** The clip's value for walk channel {@code c} at clip time {@code ticks}. */
    public float walkValue(int c, double ticks) {
        return walk.value(c, ticks);
    }

    /** The pose value of walk channel {@code c}: {@code base + amount * (clip - base)}. No allocation. */
    public float value(int c, double ticks, double amount) {
        float b = baseValue(c);
        if (amount <= 0.0) return b; // the ends are exact, not b + (w - b) rounded
        if (amount >= 1.0) return walk.value(c, ticks);
        return (float) (b + amount * (walk.value(c, ticks) - b));
    }
}
