package dev.movingcastle.castlelib.client.anim;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.RigLookLean;
import dev.movingcastle.castlelib.client.rig.RigPose;
import dev.movingcastle.castlelib.client.rig.RigPoseEvent;
import dev.movingcastle.castlelib.client.rig.RigPoseMath;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.RigEye;
import dev.movingcastle.castlelib.rig.SneakGait;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * Canon T4 part B (USER decisions.md:993, :994, :999), PROVISIONAL(sneak-walk): while a player sneaks, the legs, hips, pelvis and trunk take the
 * anatomical crouch, and while they walk sneaking they play the Blender sneak walk ({@link SneakGait}, {@code canon/sneak_walk.json}), phased by the
 * game's walk animation so the feet keep pace with the ground. This replaces vanilla's straight-legged sneak (vanilla's crouch offsets on the body, head,
 * arms and legs are taken back by the layer's weight, and the renderer's 2 px crouch drop with them: the ground contact stands the figure on the floor).
 *
 * <p>How: a pose source of the rig ({@link RigPose#activate}), active only while a sneaking player (or one still blending out) exists; it writes the
 * clip's rows like a clip playback does ({@link ResolvedClip}, {@link RigPoseMath#applyResolved}), at priority HIGH so every clip and cast pose that
 * comes after still wins its own channels. Third person and the own body draw the same pose (first person draws no legs; its arms are untouched). The
 * layer is reached only from {@code RigPose.afterSetupAnimBody}, which {@code afterSetupAnim} enters after the EMF step-aside guard, so it stands aside
 * with the rest of the hinge layer while EMF animates the model.
 *
 * <p>Blend: entering and leaving the sneak ramp one weight with the stack's smoothstep over its longest body floor ({@link AnimStack#FLOOR_LEGS}
 * ticks), from the frame the pose changes; a reversal turns round from where it is. The AnimInertia holder is not used (see the notes: it reads a
 * clip stack's group signatures, and this layer is not on the stack; the weight is continuous in value and the ramp is C1 at both ends).
 * Idle cost: one {@code isCrouching} read per drawn player while nobody sneaks; no record, no listener work.
 *
 * <p>Client thread only.
 */
public final class SneakWalk {
    /** Ticks of the enter/leave blend: the stack's longest body blend floor. */
    public static final double RAMP_TICKS = AnimStack.FLOOR_LEGS;
    /** Vanilla's crouch values that {@code HumanoidModel.setupAnim} sets (lines 193-204): taken back by the layer's weight. */
    private static final float V_BODY_X = 0.5F, V_ARM_X = 0.4F, V_LEG_Z = 4.0F, V_LEG_Y = 0.2F, V_HEAD_Y = 4.2F, V_BODY_Y = 3.2F, V_ARM_Y = 3.2F;
    /** {@code PlayerRenderer.getRenderOffset}: the crouching figure is drawn 2 px of a block lower; the stack's unit is a block at 0.9375 scale. */
    private static final float RENDER_DROP = (2F / 16F) / 0.9375F;
    /** A gap longer than this many ticks between two looks at an entity is a cut (it left view, a new world): the blend jumps to its target. */
    private static final double STALE = 10.0;

    private static final Object SOURCE = new Object();
    private static final Int2ObjectOpenHashMap<Rec> RECS = new Int2ObjectOpenHashMap<>();
    private static boolean initialised;

    /** One entity's blend: {@code p} runs 0..1 linearly in time; the weight is its smoothstep. */
    private static final class Rec {
        double p;
        double last = Double.NaN;
        /** The clip tick and amount the last drawn frame used (debug read: the numbers in the drawn line belong to these). */
        double ticks, amount;
        /** The look, the neck pitch the head origin used and the head-to-body yaw of that frame (the eye function's inputs). */
        float look, pitchArg, yawRel;
    }

    private SneakWalk() {
    }

    /** Adds the pose listener and the leave/logout listeners. Idempotent. */
    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        // canon T4 part A: the camera, the aim and the reach follow the eye this layer draws, eased by the layer's own weight (client state)
        dev.movingcastle.castlelib.rig.RigEye.sneakWeight = SneakWalk::weightFor; // 0 without a record; keeps easing out after the sneak ends
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, RigPoseEvent.class, SneakWalk::onPose);
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, e -> {
            if (e.getLevel().isClientSide() && !RECS.isEmpty()) drop(e.getEntity().getId()); // side first: the server thread never reads the client's records
        });
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> {
            RECS.clear();
            RigPose.deactivate(SOURCE);
        });
    }

    private static void drop(int id) {
        if (RECS.remove(id) != null && RECS.isEmpty()) RigPose.deactivate(SOURCE);
    }

    /**
     * The weight the eye reads for a client-level player ({@code RigEye.sneakWeight}): {@link #weight}, but 0 (and the record dropped) when the record
     * is stale, i.e. the layer has not been reached for a player for more than {@link #STALE} ticks, as while EMF animates the model and
     * {@code RigPose.afterSetupAnim} steps aside before {@link #watch}; the camera must not keep a sneak eye for a player who no longer crouches.
     */
    private static double weightFor(Player p) {
        Rec r = RECS.get(p.getId());
        if (r == null) return 0.0;
        if (p.tickCount - r.last > STALE) {
            drop(p.getId());
            return 0.0;
        }
        return smooth(r.p);
    }

    /** True for a player the layer poses: sneaking on foot (the game's crouching pose), not riding, with the canon sneak clips loaded. */
    static boolean eligible(Player p) {
        return p.isCrouching() && !p.isPassenger() && SneakGait.get() != null && AnimClientConfig.allows(ResourceLocation.fromNamespaceAndPath(AnimStack.GROUP_NAMESPACE, "locomotion"));
    }

    /** The blend weight (0..1) of {@code id} now: 0 when it has no record. Debug and tests. */
    public static double weight(int id) {
        Rec r = RECS.get(id);
        return r == null ? 0.0 : smooth(r.p);
    }

    /** The {@code /castlelib anim layers} line of the sneak layer for {@code entity} (weight, amount, clip tick), or null when it is not posed. */
    static String describe(LivingEntity entity, float partial) {
        Rec r = RECS.get(entity.getId());
        if (r == null) return null;
        SneakGait g = SneakGait.get();
        if (g == null) return null;
        float[] root = RigPose.lastRoot(entity); // shift x y z px, yaw pitch roll deg, as drawn in the last frame
        String drawn = root == null ? "root=none" : String.format(java.util.Locale.ROOT, "root=[%.2f %.2f %.2f | %.2f %.2f %.2f] ground=%.2f",
                root[0], root[1], root[2], root[3], root[4], root[5], RigPose.lastGroundOffset(entity));
        float[] d = RigPose.lastDrawn(entity);
        StringBuilder sb = new StringBuilder();
        if (d != null) { // the drawn parts after every hook: head, body, right leg, left leg (x y z xRot yRot; px, deg), then the hinge triplets in deg
            String[] names = {"head", "body", "rleg", "lleg"};
            for (int i = 0; i < 4; i++) {
                sb.append(String.format(java.util.Locale.ROOT, " %s=[%.2f %.2f %.2f | %.2f %.2f]", names[i], d[i * 5], d[i * 5 + 1], d[i * 5 + 2],
                        Math.toDegrees(d[i * 5 + 3]), Math.toDegrees(d[i * 5 + 4])));
            }
            sb.append(" hinges_body=[");
            for (int i = 20; i < 23; i++) sb.append(String.format(java.util.Locale.ROOT, "%.2f ", Math.toDegrees(d[i])));
            sb.append("] hinges_rleg=[");
            for (int i = 23; i < 29; i++) sb.append(String.format(java.util.Locale.ROOT, "%.2f ", Math.toDegrees(d[i])));
            sb.append(']');
        }
        // canon T4 part A: the eye the sneak layer's function gives (the one the camera is put at) beside the eye the drawn head gives, neck frame px (y up, z forward)
        float[] fe = new float[3], de = new float[3];
        RigEye.sneakEyePx(r.pitchArg, r.yawRel, r.look, g, r.ticks, r.amount, fe);
        String eye = RigPose.drawnEyePx(entity, de) ? String.format(java.util.Locale.ROOT, " eye_fn=[%.3f %.3f] eye_drawn=[%.3f %.3f] look=%.2f", fe[1], fe[2], de[1], de[2], r.look) : "";
        return String.format(java.util.Locale.ROOT, "locomotion: sneak_walk (canon, not a clip)  t=%.2f weight=%.3f amount=%.3f %s%s%s",
                r.ticks, smooth(r.p), r.amount, drawn, sb, eye); // the clip tick and amount of the last DRAWN frame, with the drawn parts that frame
    }

    public static int recordCount() {
        return RECS.size();
    }

    private static double smooth(double x) {
        double c = x < 0 ? 0 : x > 1 ? 1 : x;
        return c * c * (3 - 2 * c);
    }

    /**
     * Called for each drawn player body from {@code RigPose.afterSetupAnimBody}, before the pose event's gate is read: advances the entity's blend and
     * keeps the pose source active while any record exists. Takes the renderer's crouch drop back off {@code stack} by the weight.
     */
    public static void watch(LivingEntity entity, float partial, PoseStack stack, HumanoidModel<?> model) {
        if (!(entity instanceof Player p)) return;
        boolean sneak = eligible(p);
        if (!sneak && RECS.isEmpty()) return;
        int id = p.getId();
        Rec r = RECS.get(id);
        if (r == null) {
            if (!sneak) return;
            r = new Rec();
            RECS.put(id, r);
            if (RECS.size() == 1) RigPose.activate(SOURCE);
        }
        double now = p.tickCount + partial;
        double target = sneak ? 1.0 : 0.0;
        if (Double.isNaN(r.last) || now < r.last - 1.0E-6 || now - r.last > STALE) {
            r.p = Double.isNaN(r.last) ? 0.0 : target; // the first look starts the blend; a cut jumps to the target
        } else {
            double step = (now - r.last) / RAMP_TICKS;
            r.p = sneak ? Math.min(1.0, r.p + step) : Math.max(0.0, r.p - step);
        }
        r.last = now;
        if (!sneak && r.p <= 0.0) {
            drop(id);
            return;
        }
        if (stack != null && model.crouching) stack.translate(0F, (float) (-smooth(r.p) * RENDER_DROP), 0F);
    }

    private static void onPose(RigPoseEvent e) {
        if (RECS.isEmpty() || e.firstPerson()) return;
        LivingEntity entity = e.entity();
        Rec r = RECS.get(entity.getId());
        if (r == null) return;
        double w = smooth(r.p);
        if (w <= 0.0) return;
        HumanoidModel<?> hm = e.model();
        if (hm.crouching) undoVanilla(hm, (float) w);
        SneakGait gait = SneakGait.get();
        if (gait == null) return; // canon sneak clips unusable: vanilla's sneak
        ResolvedClip.Entries en = AnimClips.resolved(gait.walk().def()).forHand(false);
        float partial = e.partialTick();
        double ticks = gait.phaseTicks(entity.walkAnimation.position(partial));
        double amount = SneakGait.amount(entity.walkAnimation.speed(partial));
        r.ticks = ticks;
        r.amount = amount;
        if (entity instanceof Player pl) {
            r.look = pl.getViewXRot(partial);
            r.pitchArg = RigEye.neckDeg(pl, partial);
            r.yawRel = net.minecraft.util.Mth.wrapDegrees(net.minecraft.util.Mth.rotLerp(partial, pl.yHeadRotO, pl.yHeadRot) - net.minecraft.util.Mth.rotLerp(partial, pl.yBodyRotO, pl.yBodyRot));
        }
        // Set semantics for the body rows (see SneakPoseWriter: an add was eased by SoftLimit and bent the clip); the neck row is an offset on the look.
        // PROVISIONAL(head-follows-look): the neck row is an offset on the look. The engine now takes the root's pitch out of the head, so the pitch this
        // source put on the root is added back to the offset: the head shows what it showed before (look + neck row + waist row + root pitch), now stated on the look.
        int pitch = RigPoseMath.rootIndex(RigJoints.Channel.ROOT_PITCH);
        float pitchBefore = e.root(pitch);
        e.headAsOffset(true);
        double tilt;
        try {
            tilt = SneakPoseWriter.write(e, en, gait, ticks, amount, w);
        } finally {
            e.headAsOffset(false);
        }
        // PROVISIONAL(idle-is-the-base): a set row at weight s keeps (1 - s) of what was below (the idle's root pitch): add back what the sneak itself put on the root,
        // after - (1 - s) * before; with nothing below (before 0) that is today's after - before (as RigLookLean.onPose)
        e.addHeadOffset((float) SneakPoseWriter.addBack(e.root(pitch), pitchBefore, SneakPoseWriter.lastRootWeight()), 0F, 0F);
        e.rootPivotHip(true);
        if (tilt != 0) { // the arms keep their angles to the world under the tilt, as under the look-down lean
            double back = -Math.toRadians(tilt);
            RigLookLean.turn(hm.rightArm, back);
            RigLookLean.turn(hm.leftArm, back);
        }
    }

    /** Takes back what vanilla's crouch set on the body, head, arms and legs, by {@code w}. */
    private static void undoVanilla(HumanoidModel<?> hm, float w) {
        hm.body.xRot -= V_BODY_X * w;
        hm.rightArm.xRot -= V_ARM_X * w;
        hm.leftArm.xRot -= V_ARM_X * w;
        hm.rightLeg.z -= V_LEG_Z * w;
        hm.leftLeg.z -= V_LEG_Z * w;
        hm.rightLeg.y -= V_LEG_Y * w;
        hm.leftLeg.y -= V_LEG_Y * w;
        hm.head.y -= V_HEAD_Y * w;
        hm.body.y -= V_BODY_Y * w;
        hm.rightArm.y -= V_ARM_Y * w;
        hm.leftArm.y -= V_ARM_Y * w;
    }
}
