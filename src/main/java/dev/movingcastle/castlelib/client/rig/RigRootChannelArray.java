package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

/**
 * Canon T4 part B fix round: {@link RigChannelArray} plus the six root accumulators, as {@link RigPoseEvent} keeps them (shift x, y, z in px; yaw, pitch,
 * roll in radians), so a headless test can drive a pose source that writes the root. Pure. ({@link RigChannelArray} itself refuses root writes, and a
 * test pins that.)
 */
public final class RigRootChannelArray implements RigChannels, RigPoseMath.RootAcc {
    private final RigChannelArray plain = new RigChannelArray();
    private final float[] root = new float[6];

    /** The channels written since the last {@link #clear} ({@link RigPoseLimits#bit}); root writes are not counted, as in the event. */
    public long written() {
        return plain.written();
    }

    @Override
    public float root(int i) {
        return root[i];
    }

    @Override
    public void root(int i, float value) {
        root[i] = value;
    }

    @Override
    public float channel(int part, RigJoints.Channel channel, int hinge) {
        return plain.channel(part, channel, hinge);
    }

    @Override
    public void channel(int part, RigJoints.Channel channel, int hinge, float value) {
        plain.channel(part, channel, hinge, value);
    }

    public void clear() {
        plain.clear();
        java.util.Arrays.fill(root, 0F);
    }
}
