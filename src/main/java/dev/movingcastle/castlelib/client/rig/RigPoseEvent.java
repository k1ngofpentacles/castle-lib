package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

/**
 * Rig P2: pose any joint of a humanoid model each frame, in anatomical degrees. Fired on the client game bus
 * ({@code NeoForge.EVENT_BUS}) after the model's {@code setupAnim} (subclass arms included: zombie, skeleton) and before
 * the model, its armour and its held items draw; also in the first-person hand pass ({@link #firstPerson()}). It fires
 * ONLY while {@link RigPose#firing()}: register with {@link RigPose#listen} (always on) or keep a source active with
 * {@link RigPose#activate} / {@link RigPose#deactivate} around a {@code @SubscribeEvent} listener. Not cancellable.
 *
 * <p>Setters take joint and axis ids of {@code castlelib:rig/joints.json}, a side ({@code right}, {@code left},
 * {@code both}, or null for neck and waist) and degrees (px for {@code shoulder.elevation}). Values are clamped to the
 * table ({@link RigPoseMath}), converted with the axis sign and the left mirror, and written to the base part's angle,
 * pivot shift or hinge; overlays (sleeves, pants, jacket, hat), armour and the held item follow. Rig debug overrides
 * are applied after this event and win. In first person vanilla zeroes the arm's xRot after this event; since rig lq-47
 * Castle Lib puts back the shoulder channels a listener set in the first-person pass (flexion included) after vanilla's
 * zeroing, so a first-person pose can lift the upper arm. A pass that sets no shoulder channel leaves vanilla's draw as is.
 *
 * <pre>{@code
 * RigPose.listen(e -> {
 *     if (e.entity() == Minecraft.getInstance().player) e.set("elbow", "flexion", "right", 90); // bend the right elbow 90
 * });
 * }</pre>
 * The event object is reused: do not keep it past the listener call.
 */
public class RigPoseEvent extends Event implements RigChannels, RigPoseMath.RootAcc {
    /** Animation batch 0: the root joint's six values this frame (shift x, y, z in px; yaw, pitch, roll in radians). */
    private final float[] root = new float[6];
    private boolean rootAny;
    private boolean rootHip;
    /** Part F: the root rotation (yaw, pitch, roll, radians) the base pass wrote this frame (0 when no base played). */
    private final float[] baseRoot = new float[3];
    private boolean baseRootAny;
    /**
     * PROVISIONAL(head-follows-look): the head's offset on the look (xRot, yRot, zRot channel values, radians), the part of the neck that Castle Lib's clips
     * and canon writers write while {@link #headAsOffset} is on. The head part itself keeps vanilla's look; {@code RigPose} lays this on the look after
     * taking out what the body's turn does to the head.
     */
    private final float[] headOff = new float[3];
    private boolean headOffAny;
    private boolean headAsOffset;

    private HumanoidModel<?> model;
    private LivingEntity entity;
    private float partialTick;
    private boolean firstPerson;
    private RigJoints joints;
    private boolean touched;
    private int shoulderMask;
    private long written; // rig P4d: channels a setter wrote this frame (RigPoseLimits.bit)
    /** PROVISIONAL(idle-is-the-base): the channels the BASE pass wrote (kept apart from {@link #written}: the base is not "a writer" for the limits, the glide and the swing undo). */
    private long baseWritten;
    private boolean baseMode;
    private boolean writeHinges;
    private final float[] shift = new float[RigHingeTable.PARTS.length];
    private final float[] roll = new float[RigHingeTable.PARTS.length]; // twist chain A1: roll channel values (radians)
    private int rollMask; // bit per base part that had a roll written this frame
    private final float[] shiftZ = new float[RigHingeTable.PARTS.length]; // twist chain C: shoulder glide (px along z)
    private final float[] shiftX = new float[RigHingeTable.PARTS.length]; // twist chain F: clavicle arc, pivot moves in toward the spine (px, applied)
    private static final float[] ROLL_ANG = new float[3];
    private static final double[] ROLL_SOCKET = new double[9];

    RigPoseEvent() {
    }

    void reset(HumanoidModel<?> model, LivingEntity entity, float partialTick, boolean firstPerson, RigJoints joints) {
        this.model = model;
        this.entity = entity;
        this.partialTick = partialTick;
        this.firstPerson = firstPerson;
        this.joints = joints;
        this.touched = false;
        this.shoulderMask = 0;
        this.written = 0L;
        this.baseWritten = 0L;
        this.baseMode = false;
        this.writeHinges = RigLayers.active();
        java.util.Arrays.fill(shift, 0F);
        java.util.Arrays.fill(shiftZ, 0F);
        java.util.Arrays.fill(shiftX, 0F);
        if (rollMask != 0) java.util.Arrays.fill(roll, 0F);
        this.rollMask = 0;
        if (rootAny) java.util.Arrays.fill(root, 0F);
        this.rootAny = false;
        this.rootHip = false;
        if (baseRootAny) java.util.Arrays.fill(baseRoot, 0F);
        this.baseRootAny = false;
        if (headOffAny) java.util.Arrays.fill(headOff, 0F);
        this.headOffAny = false;
        this.headAsOffset = false;
        this.headCarried = false;
    }

    /** PROVISIONAL(rollhead-switch): a clip carries the head with the body this frame (Castle Lib's own source, not for listeners). */
    private boolean headCarried;

    public void headCarried(boolean on) {
        if (on) this.headCarried = true;
    }

    boolean headCarried() {
        return headCarried;
    }

    /**
     * Castle Lib's own sources (not for listeners): while on, writes and reads of the head part's rotation channels (neck flexion, rotation, lateral
     * flexion) go to the head offset on the look, unclamped (the engine keeps the neck inside its range at the draw), instead of to the part.
     */
    public void headAsOffset(boolean on) {
        this.headAsOffset = on;
    }

    /** True when a read or write of {@code part}'s {@code channel} goes to the head offset now ({@link #headAsOffset}). */
    public boolean headIsOffset(int part, RigJoints.Channel channel) {
        return headAsOffset && part == 0 && channel.ordinal() <= RigJoints.Channel.Z_ROT.ordinal();
    }

    /** Adds to the head offset (xRot, yRot, zRot channel values, radians); canon writers that compensate the root pitch call it. */
    public void addHeadOffset(float x, float y, float z) {
        headOff[0] += x;
        headOff[1] += y;
        headOff[2] += z;
        headOffAny = true;
        touched = true;
    }

    /** Copies the head offset into {@code dest} (3: xRot, yRot, zRot, radians); false when none was written (dest untouched). */
    boolean copyHeadOffset(float[] dest) {
        if (!headOffAny) return false;
        System.arraycopy(headOff, 0, dest, 0, 3);
        return true;
    }

    /** {@link RigPoseMath.RootAcc}: read by {@link RigPoseMath}; not for listeners. */
    @Override
    public float root(int i) {
        return root[i];
    }

    /** {@link RigPoseMath.RootAcc}: written by {@link RigPoseMath}; not for listeners. */
    @Override
    public void root(int i, float value) {
        root[i] = value;
        rootAny = true;
        touched = true;
    }

    /** Animation batch 0: a pose source that writes root rotations names the pivot they turn about (hip, else the feet). */
    public void rootPivotHip(boolean hip) {
        this.rootHip = hip;
    }

    /** Copies the six root values into {@code dest} (a read for the render hook); returns false when none was written (dest untouched). */
    boolean copyRoot(float[] dest, boolean[] hipOut) {
        if (!rootAny) return false;
        System.arraycopy(root, 0, dest, 0, 6);
        hipOut[0] = rootHip;
        return true;
    }

    /** Part F: copies the base pass's root rotation (yaw, pitch, roll, radians) into {@code dest} (3); zeros when none. */
    void copyBaseRoot(float[] dest) {
        if (baseRootAny) System.arraycopy(baseRoot, 0, dest, 0, 3);
        else dest[0] = dest[1] = dest[2] = 0F;
    }

    /**
     * Twist chain A1: turns each part with a non-zero roll about its own length ({@link RigRoll}), after the limits and
     * before the waist follow. The twist cap reads the body's rotation as the socket. Does nothing (and costs one int
     * test) when no roll was written. An arm's angles are marked as set, so the first-person pass keeps them.
     */
    void applyRolls() {
        if (rollMask == 0) return;
        RigRoll.Limits lim = joints == null ? null : RigRoll.limits(joints);
        RigWaistFollow.toMatrix(model.body.xRot, model.body.yRot, model.body.zRot, ROLL_SOCKET);
        for (int p = 0; p < roll.length; p++) {
            if ((rollMask & (1 << p)) == 0 || roll[p] == 0F) continue;
            ModelPart part = part(p);
            ROLL_ANG[0] = part.xRot;
            ROLL_ANG[1] = part.yRot;
            ROLL_ANG[2] = part.zRot;
            RigRoll.apply(ROLL_ANG, roll[p], ROLL_SOCKET, lim == null ? Float.NaN : lim.lo()[p], lim == null ? Float.NaN : lim.hi()[p]);
            part.xRot = ROLL_ANG[0];
            part.yRot = ROLL_ANG[1];
            part.zRot = ROLL_ANG[2];
            if (p == 2 || p == 3) shoulderMask |= 7 << ((p - 2) * 3);
        }
    }

    /**
     * Twist chain C: the shoulder slides with an arm a Castle Lib source posed this frame ({@link RigGlideCoupling}):
     * forward past 60 degrees of flexion, back with extension, up with the raise. A source that wrote {@code glide} or
     * {@code elevation} for that arm wins (nothing is added); an arm no source wrote (vanilla idle, walking) is untouched.
     * Runs after the limits, before the rolls.
     */
    void applyShoulderGlide() {
        RigGlideCoupling.apply(joints, this, written);
    }

    /**
     * Twist chain F: the pivot rides a clavicle arc, so any forward (z) or up (y) shift also moves it in toward the spine
     * ({@link dev.movingcastle.castlelib.rig.RigShoulderGlide#inwardPx}). The shoulder may recess into the torso: no test.
     */
    private void clavicleIn(int p, ModelPart part) {
        if (p != 2 && p != 3) return;
        float in = (float) dev.movingcastle.castlelib.rig.RigShoulderGlide.inwardPx(-shiftZ[p], -shift[p]);
        float dx = p == 2 ? in : -in; // the right arm pivot sits at -x, the left at +x
        float old = shiftX[p];
        part.x += dx - old;
        shiftX[p] = dx;
    }

    void release() {
        model = null;
        entity = null;
    }

    public LivingEntity entity() {
        return entity;
    }

    /** The model being posed: a PlayerModel for players (third and first person), any HumanoidModel otherwise. */
    public HumanoidModel<?> model() {
        return model;
    }

    public boolean isPlayerModel() {
        return model instanceof PlayerModel<?>;
    }

    public float partialTick() {
        return partialTick;
    }

    /** True in the first-person hand pass ({@code PlayerRenderer.renderHand}). */
    public boolean firstPerson() {
        return firstPerson;
    }

    /** The joint table in force (resource-pack copy). */
    public RigJoints joints() {
        return joints;
    }

    /** Sets one axis to {@code degrees} (clamped to the table). Throws IllegalArgumentException on a bad id or side. */
    public RigPoseEvent set(String joint, String axis, String side, double degrees) {
        RigPoseMath.apply(joints, this, joint, axis, side, degrees, false);
        return this;
    }

    /** Adds {@code degrees} to one axis; only the added part is clamped (card R3). */
    public RigPoseEvent add(String joint, String axis, String side, double degrees) {
        RigPoseMath.apply(joints, this, joint, axis, side, degrees, true);
        return this;
    }

    /** True once a setter wrote a value. */
    public boolean touched() {
        return touched;
    }

    /** Rig P4d: the channels written this frame by a non-base writer, for {@link RigPoseLimits#apply}. */
    long written() {
        return written;
    }

    /** PROVISIONAL(idle-is-the-base): the channels the base pass wrote this frame. */
    long baseWritten() {
        return baseWritten;
    }

    /** Castle Lib's own base pass (not for listeners): while on, channel writes are recorded in {@link #baseWritten}, not {@link #written}. */
    public void baseWriting(boolean on) {
        if (!on && baseMode && model != null) RigPose.rebaseGuard(model); // R5: the guard's reference includes the base
        if (!on && baseMode && rootAny && (root[3] != 0F || root[4] != 0F || root[5] != 0F)) { // part F: what the base's root turned by
            System.arraycopy(root, 3, baseRoot, 0, 3);
            baseRootAny = true;
        }
        this.baseMode = on;
    }

    /** Rig lq-47: the arm angle channels written ({@link RigPose#firstPersonShoulder()} bit layout). */
    int shoulderMask() {
        return shoulderMask;
    }

    private ModelPart part(int p) {
        return switch (p) {
            case 0 -> model.head;
            case 1 -> model.body;
            case 2 -> model.rightArm;
            case 3 -> model.leftArm;
            case 4 -> model.rightLeg;
            default -> model.leftLeg;
        };
    }

    /** {@link RigChannels}: read by {@link RigPoseMath}; not for listeners. */
    @Override
    public float channel(int p, RigJoints.Channel channel, int hinge) {
        if (channel.isRoot()) return root[RigPoseMath.rootIndex(channel)];
        if (headIsOffset(p, channel)) return headOff[channel.ordinal()];
        ModelPart part = part(p);
        return switch (channel) {
            case X_ROT -> part.xRot;
            case Y_ROT -> part.yRot;
            case Z_ROT -> part.zRot;
            case SHIFT_Y -> shift[p];
            case ROLL -> roll[p];
            case SHIFT_Z -> shiftZ[p];
            default -> {
                float[] h = ((RigPart) (Object) part).castlelib$hinges();
                yield h == null ? 0F : h[hinge * 3 + channel.hingeSlot()];
            }
        };
    }

    /** {@link RigChannels}: written by {@link RigPoseMath}; not for listeners. */
    @Override
    public void channel(int p, RigJoints.Channel channel, int hinge, float value) {
        if (channel.isRoot()) {
            root(RigPoseMath.rootIndex(channel), value);
            return;
        }
        if (headIsOffset(p, channel)) {
            headOff[channel.ordinal()] = value;
            headOffAny = true;
            touched = true;
            return;
        }
        ModelPart part = part(p);
        touched = true;
        if (baseMode) baseWritten |= RigPoseLimits.bit(p, channel);
        else written |= RigPoseLimits.bit(p, channel);
        if ((p == 2 || p == 3) && channel.ordinal() <= RigJoints.Channel.Z_ROT.ordinal()) {
            shoulderMask |= 1 << ((p - 2) * 3 + channel.ordinal()); // lq-47: right/left arm xRot, yRot, zRot
        }
        switch (channel) {
            case X_ROT -> part.xRot = value;
            case Y_ROT -> part.yRot = value;
            case Z_ROT -> part.zRot = value;
            case SHIFT_Y -> {
                part.y += value - shift[p];
                shift[p] = value;
                clavicleIn(p, part);
            }
            case SHIFT_Z -> { // twist chain C: the shoulder glide, applied like the shrug
                part.z += value - shiftZ[p];
                shiftZ[p] = value;
                clavicleIn(p, part);
            }
            case ROLL -> { // twist chain A1: stored, applied by applyRolls after the limits
                roll[p] = value;
                rollMask |= 1 << p;
            }
            default -> {
                if (!writeHinges) return; // Bendable Cuboids loaded: no hinge push
                RigPart rp = (RigPart) (Object) part;
                float[] h = rp.castlelib$hinges();
                int o = hinge * 3;
                float bx = h == null ? 0F : h[o], bz = h == null ? 0F : h[o + 1], tw = h == null ? 0F : h[o + 2];
                switch (channel.hingeSlot()) {
                    case 0 -> bx = value;
                    case 1 -> bz = value;
                    default -> tw = value;
                }
                rp.castlelib$setHinge(hinge, bx, bz, tw);
            }
        }
    }
}
