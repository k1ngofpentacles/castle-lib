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
public class RigPoseEvent extends Event implements RigChannels {
    private HumanoidModel<?> model;
    private LivingEntity entity;
    private float partialTick;
    private boolean firstPerson;
    private RigJoints joints;
    private boolean touched;
    private int shoulderMask;
    private long written; // rig P4d: channels a setter wrote this frame (RigPoseLimits.bit)
    private boolean writeHinges;
    private final float[] shift = new float[RigHingeTable.PARTS.length];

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
        this.writeHinges = RigLayers.active();
        java.util.Arrays.fill(shift, 0F);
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

    /** Rig P4d: the channels written this frame, for {@link RigPoseLimits#apply}. */
    long written() {
        return written;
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
        ModelPart part = part(p);
        return switch (channel) {
            case X_ROT -> part.xRot;
            case Y_ROT -> part.yRot;
            case Z_ROT -> part.zRot;
            case SHIFT_Y -> shift[p];
            default -> {
                float[] h = ((RigPart) (Object) part).castlelib$hinges();
                yield h == null ? 0F : h[hinge * 3 + channel.hingeSlot()];
            }
        };
    }

    /** {@link RigChannels}: written by {@link RigPoseMath}; not for listeners. */
    @Override
    public void channel(int p, RigJoints.Channel channel, int hinge, float value) {
        ModelPart part = part(p);
        touched = true;
        written |= RigPoseLimits.bit(p, channel);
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
