package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

/**
 * Rig P2: where {@link RigPoseMath} reads and writes channel values (already converted: radians, px for
 * {@code shift_y}, left mirror applied). {@code part} is a {@link RigHingeTable#PARTS} index; {@code hinge} is the hinge
 * index for hinge channels and ignored (-1) for the vanilla channels. Pure (no Minecraft classes).
 */
public interface RigChannels {
    float channel(int part, RigJoints.Channel channel, int hinge);

    void channel(int part, RigJoints.Channel channel, int hinge, float value);
}
