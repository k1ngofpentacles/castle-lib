package dev.movingcastle.castlelib.client.combat;

import java.util.Random;

/**
 * lq-406e part 3 (USER {@code docs/showcase/decisions.md:844}): the perfect block's sparks, pure maths (no Minecraft types, so a headless
 * test can call it). Sparks are born at the middle of the shield plate's outer face and fly outward in the plate's plane, biased toward
 * the attacker's side, past the rim; they live {@link #MIN_LIFE} to {@link #MAX_LIFE} ticks (all gone by tick 10). The spawner
 * ({@link PerfectBlockCue}) turns each {@link Spark} into one vanilla electric-spark particle.
 */
public final class RimSparkMath {
    /** PROVISIONAL(perfect-block-sparks): spark count, life (ticks) and reach (blocks from the face centre; the plate is 0.75 wide, 1.375 tall). */
    public static final int MIN_COUNT = 8, MAX_COUNT = 14, MIN_LIFE = 6, MAX_LIFE = 8;
    public static final float REACH_MIN = 1.0F, REACH_MAX = 1.4F;
    /** PROVISIONAL(perfect-block-sparks): the share of a spark's speed that points out of the plate (a hair, so the sparks clear the wood). */
    public static final float LIFT = 0.05F;
    /** PROVISIONAL(perfect-block-sparks): three in four sparks fan out around the attacker's side (gaussian, this sigma in radians); the rest go anywhere in the plane. */
    public static final float BIASED_SHARE = 0.75F, BIAS_SIGMA_RAD = 0.9F;
    /** PROVISIONAL(perfect-block-sparks): the electric spark's own size (0.075 half-extent) times this, so it reads at the rim from a block or two. */
    public static final float SPARK_SCALE = 1.6F;
    /** GlowParticle :19 (the electric spark): velocity times this after every move. */
    public static final float FRICTION = 0.96F;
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
        for (int i = 0; i < count; i++) {
            double theta = rnd.nextFloat() < BIASED_SHARE ? rnd.nextGaussian() * BIAS_SIGMA_RAD : (rnd.nextDouble() * 2.0 - 1.0) * Math.PI;
            int life = MIN_LIFE + rnd.nextInt(MAX_LIFE - MIN_LIFE + 1);
            float reach = REACH_MIN + rnd.nextFloat() * (REACH_MAX - REACH_MIN);
            float speed = reach / travel(life);
            float c = (float) Math.cos(theta), s = (float) Math.sin(theta);
            float inPlane = (float) Math.sqrt(1F - LIFT * LIFT);
            out[i] = new Spark(speed * (inPlane * (c * ux + s * vx) + LIFT * nx), speed * (inPlane * (c * uy + s * vy) + LIFT * ny),
                    speed * (inPlane * (c * uz + s * vz) + LIFT * nz), life);
        }
        return out;
    }
}
