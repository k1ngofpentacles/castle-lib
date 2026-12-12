package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.client.rig.RigPoseEvent;
import dev.movingcastle.castlelib.client.rig.RigPoseMath;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.anim.AnimInertia;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import dev.movingcastle.castlelib.rig.math.RigRootTurn;

/**
 * Canon motions M1: where {@link AnimPlayer}'s per-frame mix meets {@link AnimInertia}. One {@link State} per entity and view (the
 * first-person and the drawn pass animate different channels). After the playbacks have written their values, {@link State#finish}
 * reads each tracked channel (the mix), asks the holder for the decaying offset and adds it. Nothing is created per frame.
 */
final class AnimInertiaHook {
    private AnimInertiaHook() {
    }

    /** True for the root's three rotation channels (yaw, pitch, roll): the free, wrapping axes. */
    static boolean rootTurn(RigJoints.Channel ch) {
        return ch == RigJoints.Channel.ROOT_YAW || ch == RigJoints.Channel.ROOT_PITCH || ch == RigJoints.Channel.ROOT_ROLL;
    }

    static final class State {
        private final AnimInertia.Holder holder = new AnimInertia.Holder();
        private final RigJoints.Axis[] axis = new RigJoints.Axis[AnimInertia.CAPACITY];
        private final String[] side = new String[AnimInertia.CAPACITY];
        private final RigJoints.Channel[] channel = new RigJoints.Channel[AnimInertia.CAPACITY];
        private final int[] part = new int[AnimInertia.CAPACITY], hinge = new int[AnimInertia.CAPACITY], group = new int[AnimInertia.CAPACITY];
        private final boolean[] touched = new boolean[AnimInertia.CAPACITY];
        private final double[] len = new double[6];

        /** Start of a frame: finds which groups changed hands since the last frame. */
        void begin(AnimStack stack, double now) {
            for (int g = 0; g < 6; g++) len[g] = holder.observe(stack, 1 << g, now);
        }

        /** A playback is about to write entry {@code i}: that channel is tracked this frame. */
        void touch(ResolvedClip.Entries en, int i, int groupBit) {
            int k = ((en.part[i] + 1) << 12) | (en.channel[i].ordinal() << 4) | (en.hinge[i] + 1);
            int s = holder.slot(k);
            if (s < 0) return;
            axis[s] = en.axis[i];
            side[s] = en.side[i];
            channel[s] = en.channel[i];
            part[s] = en.part[i];
            hinge[s] = en.hinge[i];
            group[s] = Integer.numberOfTrailingZeros(groupBit);
            holder.bind(s, group[s]);
            if (rootTurn(en.channel[i])) holder.markWrapped(s); // PROVISIONAL(dodge-roll-v1): the root's rotations wrap at 360, their differences take the short way
            touched[s] = true;
        }

        /** End of the frame: adds each tracked channel's offset to what the playbacks wrote. */
        void finish(RigPoseEvent e, double now) {
            for (int s = 0; s < AnimInertia.CAPACITY; s++) {
                if (!holder.isUsed(s)) continue;
                if (!touched[s] && !holder.isActive(s)) {
                    holder.release(s);
                    continue;
                }
                touched[s] = false;
                double mix = RigPoseMath.readResolved(e, axis[s], side[s], part[s], channel[s], hinge[s]);
                double off = holder.step(s, mix, now, len[group[s]]);
                if (off == 0) continue;
                if (rootTurn(channel[s])) { // a free axis: the sum reduced to -180..180, so the next frame, the lift and the next clip see an ordinary angle
                    e.channel(part[s], channel[s], hinge[s], axis[s].toChannel(side[s], RigRootTurn.wrap(mix + off)));
                    continue;
                }
                if (e.headIsOffset(part[s], channel[s])) e.channel(part[s], channel[s], hinge[s], axis[s].toChannel(side[s], mix + off)); // the head offset is not clamped
                else RigPoseMath.applyResolved(e, axis[s], side[s], part[s], channel[s], hinge[s], off, true);
            }
        }
    }
}
