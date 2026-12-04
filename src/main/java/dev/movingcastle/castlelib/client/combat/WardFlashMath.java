package dev.movingcastle.castlelib.client.combat;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * lq-378: the pure maths of the perfect block's ward flash (no Minecraft types, so a headless test can call it). The numbers
 * of the host's ward flash (size, life, alpha ramp, frame count) are facts read from its particle, not copied code.
 */
public final class WardFlashMath {
    /** The sheet's frames: {@code textures/particle/ward_flash.png} is 16 frames of 128 px side by side. */
    public static final int FRAMES = 16;
    /** The host's life: 12 plus nextInt(5). */
    public static final int BASE_LIFE = 12, LIFE_JITTER = 5;
    /** The quad stands this far off the shield's face (blocks; brief lq-378). */
    public static final float OFF_FACE = 0.02F;
    /**
     * The vanilla shield's outer face, in the item's own space. {@code ShieldModel.createLayer} :35 plate box z -2..-1 (1/16 block),
     * and {@code BlockEntityWithoutLevelRenderer.renderByItem} :141 scales the model by (1, -1, -1), so the outer face sits at
     * z = +2/16 facing +z. {@code ItemRenderer.render} :124 translates the item by (-0.5, -0.5, -0.5) before the renderer draws.
     */
    public static final float PLATE_FRONT_Z = 2F / 16F;
    public static final float ITEM_ORIGIN = -0.5F;
    /**
     * lq-378c: the plate's body-side face, in the item's own space: the same plate box (z -2..-1, {@code ShieldModel.createLayer} :35)
     * flipped by the renderer's (1, -1, -1) scale sits at z = 1/16 to 2/16, so the inner face (the handle side) is at +1/16 facing -z.
     * Vanilla's {@code shield_blocking} first-person display turns the shield 180 degrees about y, so in the own view this is the face
     * the blocker sees.
     */
    public static final float PLATE_BACK_Z = 1F / 16F;

    /**
     * lq-378c: which plate face the camera sees. Takes the squared distances from the camera to the front face centre
     * ({@link #PLATE_FRONT_Z}) and to the back face centre ({@link #PLATE_BACK_Z}); returns +1 for the front face (bias along +z toward
     * the camera) or -1 for the back face (bias along -z). A tie takes the front.
     */
    public static float cameraFacingSign(float distFrontSq, float distBackSq) {
        return distBackSq < distFrontSq ? -1F : 1F;
    }

    /** lq-378c: the item-space z of the face chosen by {@link #cameraFacingSign}. */
    public static float faceZ(float sign) {
        return ITEM_ORIGIN + (sign < 0F ? PLATE_BACK_Z : PLATE_FRONT_Z);
    }
    /** The fallback (no fresh frame): 0.6 ahead of the body at this share of its height, normal straight ahead. */
    public static final float FALLBACK_AHEAD = 0.6F, FALLBACK_HEIGHT_SHARE = 0.65F;
    /** The contact flash: the host's shield spark at {@code scale 3.5}: half-extent {@code scale * 0.1} (ShieldSparkParticle :24), 0.7 blocks across. */
    public static final float SPARK_SCALE = 3.5F;
    public static final int SPARK_AGE = 2, SPARK_COLOR = 0xFFFFFF;

    private WardFlashMath() {
    }

    /**
     * The face centre and its outward normal from {@code frame}: the matrix that takes the item's display-transformed space
     * (the pose stack after the hand frame, times the display transform) to the output space. Both outputs are in that space.
     * The normal is the model's +z mapped through the frame's linear part, normalised.
     */
    public static void face(Matrix4f frame, Vector3f centre, Vector3f normal) {
        frame.transformPosition(ITEM_ORIGIN, ITEM_ORIGIN, ITEM_ORIGIN + PLATE_FRONT_Z, centre);
        frame.transformDirection(0F, 0F, 1F, normal);
        if (normal.lengthSquared() > 1e-12F) normal.normalize();
        else normal.set(0F, 0F, 1F);
    }

    /** Flips {@code normal} when it points toward the body point (the holder's side of the plate): the flash blooms outward. True when flipped. */
    public static boolean orientAway(Vector3f centre, Vector3f normal, double bodyX, double bodyY, double bodyZ) {
        double d = normal.x * (centre.x - bodyX) + normal.y * (centre.y - bodyY) + normal.z * (centre.z - bodyZ);
        if (d >= 0.0) return false;
        normal.negate();
        return true;
    }

    /** The fallback point (an offset from the holder's feet; add the feet position in doubles) and normal for a holder facing {@code yawDeg}, {@code height} tall. */
    public static void fallback(float yawDeg, float height, Vector3f offset, Vector3f normal) {
        double yaw = Math.toRadians(yawDeg);
        float fx = (float) -Math.sin(yaw), fz = (float) Math.cos(yaw);
        normal.set(fx, 0F, fz);
        offset.set(fx * FALLBACK_AHEAD, height * FALLBACK_HEIGHT_SHARE, fz * FALLBACK_AHEAD);
    }

    /** The sprite frame for a particle at {@code progress} (age over life): {@code min(15, (int)(16 * progress))}, never below 0. */
    public static int frameIndex(float progress) {
        return Math.max(0, Math.min(FRAMES - 1, (int) (FRAMES * progress)));
    }

    /** The quad's half-extent from a gaussian draw: {@code clamp(0.7 + g * 0.15, 0.2, 1.2)}. */
    public static float halfExtent(double gaussian) {
        float s = 0.7F + (float) gaussian * 0.15F;
        return Math.max(0.2F, Math.min(1.2F, s));
    }

    /** The host's alpha ramp: up over the first fifth of the life, then down; halved. */
    public static float alpha(int age, int lifetime) {
        float threshold = lifetime / 5.0F;
        float raw = age <= threshold ? age / threshold : (float) (lifetime - age) / lifetime;
        return Math.max(0F, raw) / 2.0F;
    }

    /** The quad's rotation: its +z onto {@code normal}, then rolled {@code rollRad} about it. */
    public static Quaternionf faceRotation(Vector3f normal, float rollRad, Quaternionf out) {
        return out.rotationTo(0F, 0F, 1F, normal.x, normal.y, normal.z).rotateZ(rollRad);
    }

    /** The host's shield spark sheet: 9 frames, {@code (int)(progress * 9)} (ShieldSparkParticle :33). */
    public static final int SPARK_FRAMES = 9;

    /** A length in blocks as a length in the item's space, whose frame (hand frame times display transform) scales by {@code frameScale}: a frame at 0.5 gives twice. */
    public static float toItemSpace(float blocks, float frameScale) {
        return frameScale > 1e-6F ? blocks / frameScale : blocks;
    }

    /** The spark's frame at {@code age} of its {@link #SPARK_AGE}: {@code min(8, (int)(age / life * 9))}. */
    public static int sparkFrame(int age) {
        return Math.max(0, Math.min(SPARK_FRAMES - 1, (int) ((float) age / SPARK_AGE * SPARK_FRAMES)));
    }

    /** The spark's alpha at {@code age}: {@code 1 * (1 - progress)} (ShieldSparkParticle :20-22); 0 once past its age. */
    public static float sparkAlpha(int age) {
        return age >= SPARK_AGE ? 0F : 1F - (float) age / SPARK_AGE;
    }

    /** Across (blocks) of the shield spark quad for {@code scale}: twice the half-extent {@code scale * 0.1}. */
    public static float sparkAcross(float scale) {
        return scale * 0.1F * 2F;
    }
}
