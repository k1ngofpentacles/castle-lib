package dev.movingcastle.castlelib.client.combat;

import java.util.Random;

/**
 * lq-406e part 3 (USER {@code docs/showcase/decisions.md:844}): the perfect block's sparks, pure maths (no Minecraft types, so a headless
 * test can call it). Sparks are born at the middle of the shield plate's outer face and fly outward in the plate's plane, biased toward
 * every direction (lq-406e part 4: 12 to 16 sparks, even spread, a lean toward the attacker along the normal, 0.70 friction), past the rim; they live {@link #MIN_LIFE} to {@link #MAX_LIFE} ticks (all gone by tick 10). The spawner
 * ({@link PerfectBlockCue}) turns each {@link Spark} into one vanilla electric-spark particle.
 */
public final class RimSparkMath {
    /** PROVISIONAL(perfect-block-sparks): spark count, life (ticks) and reach (blocks from the face centre; the plate is 0.75 wide, 1.375 tall). */
    public static final int MIN_COUNT = 12, MAX_COUNT = 16, MIN_LIFE = 6, MAX_LIFE = 8;
    /**
     * PROVISIONAL(perfect-block-sparks), lq-406e part 4: the in-plane first-tick speed (blocks per tick). Above 0.45 so the spark is past the plate's
     * half width (0.375) after tick 1; with {@link #FRICTION} the in-plane reach after tick 2 is 1.7 times it (over 0.75) and the final reach 1.3 to 1.5.
     */
    public static final float SPEED_MIN = 0.452F, SPEED_MAX = 0.458F;
    /**
     * PROVISIONAL(perfect-block-sparks), lq-406e part 5: each spark's speed is the base above times a factor in this range (so the slowest, 0.8 of the
     * base, is still 0.452 after tick 1), and its in-plane angle is off the even spread by up to this many degrees either way.
     */
    public static final float SPEED_FACTOR_MIN = 1.0F, SPEED_FACTOR_MAX = 1.2F, ANGLE_JITTER_DEG = 15F;
    /** PROVISIONAL(perfect-block-sparks), lq-406e part 5: a spark's drawn size at the end of its life, as a share of its size at birth (linear fall). */
    public static final float END_SIZE = 0.5F;

    /** The drawn-size factor of a spark {@code age} ticks (with partial tick) into a life of {@code life} ticks: 1 at birth, {@link #END_SIZE} at death. */
    public static float sizeFactor(float age, int life) {
        float t = Math.max(0F, Math.min(1F, age / Math.max(1, life)));
        return 1F - (1F - END_SIZE) * t;
    }
    /**
     * PROVISIONAL(perfect-block-sparks): the share of a spark's total speed along the plate's outer normal (toward the attacker), so the fan opens
     * toward the attacker as well as past the rim. The old attacker-side gaussian bias ({@code BIASED_SHARE}, {@code BIAS_SIGMA_RAD}) is removed:
     * the in-plane angle is now spread evenly round the whole circle (one spark per equal slice, jittered).
     */
    public static final float NORMAL_SHARE_MIN = 0.20F, NORMAL_SHARE_MAX = 0.25F;
    /** PROVISIONAL(perfect-block-sparks): the electric spark's own size (0.075 half-extent) times this, so it reads at the rim from a block or two. */
    public static final float SPARK_SCALE = 1.6F;
    /**
     * PROVISIONAL(perfect-block-sparks): our friction for the sparks (the vanilla electric spark's is 0.96, too floaty: set on the particle through the
     * access-transformed {@code Particle.friction}). Hard slowing: the spark travels at most 1/(1-f) = 3.3 times its first-tick speed.
     */
    public static final float FRICTION = 0.70F;
    /** ParticleEngine's electric-spark provider multiplies the velocity it is given by this (GlowParticle.ElectricSparkProvider :SPEED_FACTOR). */
    public static final float PROVIDER_SPEED_FACTOR = 0.25F;

    /** A spark's velocity (blocks per tick, as it should move) and life in ticks. */
    public record Spark(float vx, float vy, float vz, int life) {
    }

    private RimSparkMath() {
    }

    /** Blocks travelled in {@code life} ticks per block of first-tick speed: {@code sum 0.96^k, k < life}. */
    public static float travel(int life) {
        float sum = 0F, f = 1F;
        for (int k = 0; k < life; k++) {
            sum += f;
            f *= FRICTION;
        }
        return sum;
    }

    /**
     * The sparks for a plate whose outer normal is {@code (nx, ny, nz)} (unit), the attacker lying toward {@code (ax, ay, az)} (any length;
     * zero or along the normal means no side: the bias then falls on the plate's up).
     */
    public static Spark[] sparks(Random rnd, float nx, float ny, float nz, float ax, float ay, float az) {
        // u: the attacker's direction projected into the plane; v = n x u
        float d = ax * nx + ay * ny + az * nz;
        float ux = ax - d * nx, uy = ay - d * ny, uz = az - d * nz;
        float ul = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (ul < 1e-3F) {
            // no attacker side: the plate's up (the world's up projected into the plane; the plane's own axis when the plate lies flat)
            ux = -ny * nx;
            uy = 1F - ny * ny;
            uz = -ny * nz;
            ul = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
            if (ul < 1e-3F) {
                ux = 1F;
                uy = 0F;
                uz = 0F;
                float dn = nx;
                ux -= dn * nx;
                uy -= dn * ny;
                uz -= dn * nz;
                ul = (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
            }
        }
        ux /= ul;
        uy /= ul;
        uz /= ul;
        float vx = ny * uz - nz * uy, vy = nz * ux - nx * uz, vz = nx * uy - ny * ux;
        int count = MIN_COUNT + rnd.nextInt(MAX_COUNT - MIN_COUNT + 1);
        Spark[] out = new Spark[count];
        double slice = 2.0 * Math.PI / count, offset = rnd.nextDouble() * 2.0 * Math.PI;
        for (int i = 0; i < count; i++) {
            // one spark per equal slice of the circle, jittered inside it: every quadrant of the plate gets some
            double theta = offset + (i + rnd.nextDouble()) * slice
                    + Math.toRadians((rnd.nextDouble() * 2.0 - 1.0) * ANGLE_JITTER_DEG);
            int life = MIN_LIFE + rnd.nextInt(MAX_LIFE - MIN_LIFE + 1);
            float inPlaneSpeed = (SPEED_MIN + rnd.nextFloat() * (SPEED_MAX - SPEED_MIN))
                    * (SPEED_FACTOR_MIN + rnd.nextFloat() * (SPEED_FACTOR_MAX - SPEED_FACTOR_MIN));
            float lean = NORMAL_SHARE_MIN + rnd.nextFloat() * (NORMAL_SHARE_MAX - NORMAL_SHARE_MIN);
            float inPlane = (float) Math.sqrt(1F - lean * lean);
            float speed = inPlaneSpeed / inPlane; // total speed: the normal part is lean of it
            float c = (float) Math.cos(theta), s = (float) Math.sin(theta);
            out[i] = new Spark(speed * (inPlane * (c * ux + s * vx) + lean * nx), speed * (inPlane * (c * uy + s * vy) + lean * ny),
                    speed * (inPlane * (c * uz + s * vz) + lean * nz), life);
        }
        return out;
    }
}
