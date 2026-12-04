package dev.movingcastle.castlelib.anim;

/**
 * Pure helpers of the signal wire (animation batch 0 part C): the direction code, the packed arguments and the late-signal
 * skip. No Minecraft types, so tests reach them without a world.
 */
public final class AnimSignalMath {
    /** Direction codes relative to a body: in front, behind, to its left, to its right. */
    public static final int FRONT = 0, BACK = 1, LEFT = 2, RIGHT = 3;
    /** Ticks a late signal never skips (the impact frames; design "Latency": a clip starts at {@code max(0, elapsed - 2)}). */
    public static final double NEVER_SKIP_TICKS = 2.0;

    private AnimSignalMath() {
    }

    /**
     * The code of the direction ({@code dx}, {@code dz}) (world horizontal, from the body outwards) relative to a body
     * facing {@code yawDeg} (Minecraft yaw: 0 faces +z, forward is (-sin, cos), the body's right is (-cos, -sin)).
     * A zero vector reads as {@link #FRONT}. The larger of the two components decides; a tie goes to front/back.
     */
    public static int direction(double dx, double dz, float yawDeg) {
        if (dx * dx + dz * dz < 1.0E-8) return FRONT;
        double y = Math.toRadians(yawDeg);
        double fx = -Math.sin(y), fz = Math.cos(y);
        double rx = -Math.cos(y), rz = -Math.sin(y);
        double fwd = dx * fx + dz * fz;
        double right = dx * rx + dz * rz;
        if (Math.abs(fwd) >= Math.abs(right)) return fwd >= 0 ? FRONT : BACK;
        return right > 0 ? RIGHT : LEFT;
    }

    /** Hitstun argument: the tier ordinal in the low 3 bits, the attacker's direction code in bits 3-4. */
    public static int hitstunArg(int tierOrdinal, int directionCode) {
        return (tierOrdinal & 7) | ((directionCode & 3) << 3);
    }

    public static int hitstunTier(int arg) {
        return arg & 7;
    }

    public static int hitstunDirection(int arg) {
        return (arg >> 3) & 3;
    }

    /** The clip time (ticks) a signal starts at: {@code max(0, elapsed - 2)}. */
    public static double startOffset(double elapsedTicks) {
        return Math.max(0.0, elapsedTicks - NEVER_SKIP_TICKS);
    }
}
