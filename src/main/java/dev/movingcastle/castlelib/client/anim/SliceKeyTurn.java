package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.client.rig.RigChannels;
import dev.movingcastle.castlelib.client.rig.RigPoseMath;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.RigPoseTimeline;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import dev.movingcastle.castlelib.rig.anim.AnimMix;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import dev.movingcastle.castlelib.rig.math.RigRootTurn;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;

/**
 * The look the head keys read (combat slice; the user's rule "the arm takes the pose for where the head is now", applied per view; combat executive's order
 * 2026-12-12). Pure (no client classes), so the headless tests run the very code the client runs. Client thread (one instance, scratch kept).
 *
 * <p>PROVISIONAL(own-view-key-yaw), until the four fast looks down and the backstep are filmed again: the yaw is the head as THAT view draws it against the
 * body. The own view (first person with the own body drawn) draws the head at the camera's yaw ({@code OwnBodyDraw.headYaw}: {@code getViewYRot}); every
 * other view (third person, other players, the F5 view of the local player, the inventory figure) draws it at the {@code yHeadRot} lerp. {@code SliceLive}
 * asks {@code OwnBodyDraw.headYaw}, the same call the renderer's head hook makes, so the keys and the drawn head cannot part.
 *
 * <p>PROVISIONAL(keys-beyond-stance), until the four fast looks down and the backstep are filmed again: the keys were solved for the look against the body yaw
 * with each posture's OWN stance in the chest (the raised guard's root yaw 12 and waist twist 5.283). A chest turned further than that stance is subtracted:
 * {@code keyYaw = look - extra}, {@code extra = (drawn root yaw + drawn waist rotation) - (the posture's own root yaw + waist rotation)}, all in the joint
 * table's degrees (both + turn the chest to its right, the sense of the look's yaw; the own-view probe: the drawn head yRot = netHeadYaw - 12 under the guard's
 * root yaw 12, the guard's head netHeadYaw - 17.3 = - (12 + 5.28)). "Drawn" is what the playing clips of this pass write to the root's rotation and the
 * waist's rotation_right, in the engine's order (locomotion, gesture, action, tell, offset), from the same samples, weights, masks, mirror, set/add rule
 * ({@link AnimMix#adds}, {@code add_joints}), the root's one-rotation write ({@link AnimRootWrite}, seeded with the real writer's last triple) and the joint
 * clamp ({@link RigPoseMath#applyResolved}); "own" is the same replay of the key-bound posture playbacks alone, from the same start. Not in it: the engine's
 * handover offsets ({@code AnimInertia}, added after the layers), the guard's stages, the look solve's neck cut, pose sources outside the clip stack.
 *
 * <p>The order problem: the posture clip that steps the keys plays on the action layer, the backstep on the tell layer after it. This replay runs before the
 * layers ({@code AnimPlayer.onPose}). Cost: nothing unless a key-bound posture plays and another shown clip has a root rotation or waist rotation row; then one
 * extra {@link AnimClipDef#sample} per clip that has such rows (the posture's and the turning clip's), per pass.
 */
public final class SliceKeyTurn {
    /** What the replay needs of a playback: its resolved rows for its hand, whether it is a key-bound posture (the stance), and its phase for this frame. */
    public interface Source {
        @Nullable
        ResolvedClip.Entries entries(AnimStack.Playback p);

        /** True for a playback whose rows ARE the stance the keys were solved with: a key-bound posture clip (not a blow). */
        boolean own(AnimStack.Playback p);

        /** Brings a distance, state or use clip's phase to this frame before its clip time is read (idempotent). */
        default void prepare(AnimStack.Playback p) {
        }
    }

    // ---- the yaw the keys read ----

    /**
     * PROVISIONAL(own-view-key-yaw), PROVISIONAL(keys-beyond-stance): the key yaw (degrees, + toward the body's right; unmirrored) from {@code headYaw}, the
     * head's yaw as the view draws it, {@code bodyYaw} the body's lerped yaw, and {@code turn} the chest turn beyond the stance. With {@code turn == 0} it is
     * the old read bit for bit: {@code wrapDegrees(headYaw - bodyYaw)} in float.
     */
    public static double keyYaw(float headYaw, float bodyYaw, double turn) {
        float look = Mth.wrapDegrees(headYaw - bodyYaw);
        return turn == 0.0 ? look : Mth.wrapDegrees(look - turn);
    }

    // ---- the chest turn beyond the stance ----

    /** The two channels the replay touches, starting from what the pose holds before the layers: the root's six rows and the waist's twist. */
    private static final class Store implements RigChannels, RigPoseMath.RootAcc {
        final float[] root = new float[6];
        float waist;
        boolean waistRead;
        RigChannels start;

        void begin(RigChannels startCh, RigPoseMath.RootAcc startRoot) {
            for (int i = 0; i < 6; i++) root[i] = startRoot.root(i);
            start = startCh;
            waistRead = false;
        }

        @Override
        public float channel(int part, RigJoints.Channel channel, int hinge) {
            if (!waistRead) {
                waist = start.channel(part, channel, hinge);
                waistRead = true;
            }
            return waist;
        }

        @Override
        public void channel(int part, RigJoints.Channel channel, int hinge, float value) {
            waist = value;
            waistRead = true;
        }

        @Override
        public float root(int i) {
            return root[i];
        }

        @Override
        public void root(int i, float value) {
            root[i] = value;
        }
    }

    private final Store drawn = new Store(), own = new Store();
    private final RigRootTurn turnDrawn = new RigRootTurn(), turnOwn = new RigRootTurn();
    private final float[] sample = new float[AnimClipDef.MAX_CHANNELS];
    private final double[] weight = new double[6];
    @Nullable
    private RigJoints.Axis yawAxis, waistAxis;
    private String waistSide;
    private int waistPart, waistHinge;
    private double lastRoot, lastWaist;

    /** The root-yaw part of the last {@link #extra} (degrees, drawn minus own). For tests and probes. */
    public double lastRoot() {
        return lastRoot;
    }

    /** The waist part of the last {@link #extra} (degrees, drawn minus own). For tests and probes. */
    public double lastWaist() {
        return lastWaist;
    }

    /**
     * The chest turn beyond the posture's own stance in this pass (degrees, the joint table's sense: + to the right; 0 when none). {@code stack} updated to
     * {@code now}; {@code fp}: the first-person hand pass; {@code startCh} / {@code startRoot}: the pose before the layers (the event); {@code seed}: this
     * view's root rotation writer (its last triple), null when it never wrote.
     *
     * <p>The hand pass is always 0, so its read is the old one (the yHeadRot lerp, no turn): it draws the arm parts alone ({@code PlayerRenderer.renderHand},
     * {@code RigPose.afterFirstPersonSetupAnim}): the root's turn ({@code RigPose.applyRoot}) and the arms carried by the waist ({@code RigPose.followWaist})
     * are only on the body draw, so a root or waist row a slice clip writes there (its whole-body rows, {@code AnimPlayer.play}) turns no drawn chest.
     */
    public double extra(AnimStack stack, double now, boolean fp, Source src, RigChannels startCh, RigPoseMath.RootAcc startRoot,
                        @Nullable RigRootTurn seed) {
        lastRoot = 0;
        lastWaist = 0;
        if (fp) return 0; // the hand pass draws no chest: no root turn, no waist follow
        boolean anyOwn = false, anyOther = false;
        for (AnimClipDef.Layer layer : AnimMix.ORDER) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = stack.get(layer, i);
                if (!p.def.view().shows(false) || p.def.base()) continue; // a base clip is played by its own pass (AnimPlayer.onBase)
                if (src.own(p)) {
                    anyOwn = true;
                } else if (!anyOther) {
                    ResolvedClip.Entries en = src.entries(p);
                    anyOther = en != null && en.turns();
                }
            }
        }
        if (!anyOwn || !anyOther) return 0; // standing, walking forward, every state with no other chest turn: exactly the old read
        drawn.begin(startCh, startRoot);
        own.begin(startCh, startRoot);
        turnDrawn.copyFrom(seed);
        turnOwn.copyFrom(seed);
        yawAxis = null;
        waistAxis = null;
        int tell = -1;
        for (AnimClipDef.Layer layer : AnimMix.ORDER) {
            int count = stack.count(layer);
            for (int i = 0; i < count; i++) {
                AnimStack.Playback p = stack.get(layer, i);
                AnimClipDef def = p.def;
                if (!def.view().shows(false) || def.base()) continue;
                ResolvedClip.Entries en = src.entries(p);
                if (en == null || !en.turns()) continue;
                boolean isOwn = src.own(p);
                boolean offset = layer == AnimClipDef.Layer.OFFSET;
                if (offset && tell < 0) tell = stack.tellHeld(now);
                src.prepare(p);
                double ct = p.clipTime(now);
                for (int g = 0; g < 6; g++) weight[g] = p.weight(1 << g, now);
                def.sample(ct, sample);
                if ((def.mask().groups() & AnimMask.G_ROOT) != 0) {
                    boolean add = AnimMix.adds(offset, def.mode(), false);
                    AnimRootWrite.write(drawn, en, sample, weight, false, false, add, offset, tell, turnDrawn);
                    if (isOwn) AnimRootWrite.write(own, en, sample, weight, false, false, add, offset, tell, turnOwn);
                    if (yawAxis == null) {
                        for (int j = 0; j < en.n; j++) if (en.channel[j] == RigJoints.Channel.ROOT_YAW) yawAxis = en.axis[j];
                    }
                }
                for (int j = 0; j < en.n; j++) {
                    if (!en.chest[j]) continue;
                    int group = en.group[j];
                    double w = weight[Integer.numberOfTrailingZeros(group)];
                    if (w <= 0) continue;
                    if (waistAxis == null) {
                        waistAxis = en.axis[j];
                        waistSide = en.side[j];
                        waistPart = en.part[j];
                        waistHinge = en.hinge[j];
                    }
                    double v = en.flip[j] ? -sample[en.chan[j]] : sample[en.chan[j]];
                    boolean adds = AnimMix.adds(offset, def.mode(), en.add[j]);
                    waistWrite(drawn, en, j, w, v, adds, offset, tell);
                    if (isOwn) waistWrite(own, en, j, w, v, adds, offset, tell);
                }
            }
        }
        if (yawAxis != null) {
            lastRoot = RigRootTurn.wrap(yawAxis.fromChannel(RigJoints.CENTER, drawn.root[AnimRootWrite.ROOT_YAW_I])
                    - yawAxis.fromChannel(RigJoints.CENTER, own.root[AnimRootWrite.ROOT_YAW_I]));
        }
        if (waistAxis != null) {
            lastWaist = RigPoseMath.readResolved(drawn, waistAxis, waistSide, waistPart, RigJoints.Channel.TWIST, waistHinge)
                    - RigPoseMath.readResolved(own, waistAxis, waistSide, waistPart, RigJoints.Channel.TWIST, waistHinge);
        }
        return lastRoot + lastWaist;
    }

    /** One waist rotation write, as {@code AnimPlayer.play} writes a row: add (weight x value, the offset layer's cap) or set (toward the value by the weight), clamped on the added part. */
    private static void waistWrite(Store s, ResolvedClip.Entries en, int j, double w, double v, boolean adds, boolean offset, int tell) {
        double delta;
        if (adds) {
            delta = RigPoseTimeline.blendAdd(w, v);
            if (offset && en.angle[j]) delta = AnimStack.capOffset((float) delta, (tell & en.group[j]) != 0);
        } else {
            double cur = RigPoseMath.readResolved(s, en.axis[j], en.side[j], en.part[j], en.channel[j], en.hinge[j]);
            delta = RigPoseTimeline.setDelta(cur, w, v);
        }
        RigPoseMath.applyResolved(s, en.axis[j], en.side[j], en.part[j], en.channel[j], en.hinge[j], delta, true);
    }
}
