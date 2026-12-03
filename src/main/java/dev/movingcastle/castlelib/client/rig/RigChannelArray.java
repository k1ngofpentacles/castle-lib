package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

import java.util.Arrays;

/**
 * Rig P2: {@link RigChannels} over plain arrays (6 base parts: 3 angles, a pivot shift, {@code MAX_HINGES} hinge triples).
 * Pure, so the headless tests drive {@link RigPoseMath} exactly as {@link RigPoseEvent} does.
 */
public final class RigChannelArray implements RigChannels {
    private static final int N = RigHingeTable.PARTS.length;
    private final float[] angle = new float[N * 3];
    private final float[] shift = new float[N];
    private final float[] roll = new float[N];
    private final float[] shiftZ = new float[N];
    private final float[] hinge = new float[N * RigHingeTable.MAX_HINGES * 3];
    private long written;

    /** Rig P4d: the channels written since the last {@link #clear} ({@link RigPoseLimits#bit}), as {@link RigPoseEvent} keeps. */
    public long written() {
        return written;
    }

    @Override
    public float channel(int part, RigJoints.Channel channel, int hinge) {
        return switch (channel) {
            case X_ROT, Y_ROT, Z_ROT -> angle[part * 3 + channel.ordinal()];
            case SHIFT_Y -> shift[part];
            case ROLL -> roll[part];
            case SHIFT_Z -> shiftZ[part];
            default -> this.hinge[(part * RigHingeTable.MAX_HINGES + hinge) * 3 + channel.hingeSlot()];
        };
    }

    @Override
    public void channel(int part, RigJoints.Channel channel, int hinge, float value) {
        written |= RigPoseLimits.bit(part, channel);
        switch (channel) {
            case X_ROT, Y_ROT, Z_ROT -> angle[part * 3 + channel.ordinal()] = value;
            case SHIFT_Y -> shift[part] = value;
            case ROLL -> roll[part] = value;
            case SHIFT_Z -> shiftZ[part] = value;
            default -> this.hinge[(part * RigHingeTable.MAX_HINGES + hinge) * 3 + channel.hingeSlot()] = value;
        }
    }

    /** Channel value by part name (tests): {@code hinge} -1 for the vanilla channels. */
    public float value(String part, String channelId, int hinge) {
        return channel(RigHingeTable.partIndex(part), RigJoints.Channel.byId(channelId), hinge);
    }

    public void clear() {
        written = 0L;
        Arrays.fill(angle, 0F);
        Arrays.fill(shift, 0F);
        Arrays.fill(roll, 0F);
        Arrays.fill(shiftZ, 0F);
        Arrays.fill(hinge, 0F);
    }
}
