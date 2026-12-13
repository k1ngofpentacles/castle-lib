package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.mixin.client.rig.ModelPartAccessor;
import dev.movingcastle.castlelib.rig.math.RigChain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Rig P2: the public pose API and the render hooks behind it.
 * <ul>
 * <li>{@link #listen(Consumer)}: a permanent {@link RigPoseEvent} listener (the event then fires for every humanoid
 * drawn). {@link #activate(Object)} / {@link #deactivate(Object)}: a pose source while it is active (for
 * {@code @SubscribeEvent} listeners that only need frames while, say, a cast runs). With neither, nothing fires: the
 * render hooks read two volatile booleans and return.</li>
 * <li>{@link #handFrame}: the hand segment's frame of a bent arm, for consumers that place things at the hand.</li>
 * </ul>
 * Hook points (mixins in {@code mixin/client/rig}): after {@code setupAnim} in {@code LivingEntityRenderer.render}
 * (third person, every humanoid: the subclass arms of zombies and skeletons are final there), after {@code setupAnim} in
 * {@code PlayerRenderer.renderHand} (first person), and after {@code translateToHand} in
 * {@code ItemInHandLayer.renderArmWithItem} (the held item follows the hand). Client thread only.
 */
public final class RigPose {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static final Set<Object> SOURCES = ConcurrentHashMap.newKeySet();
    private static int listeners;
    private static volatile boolean firing;

    private static final RigPoseEvent EVENT = new RigPoseEvent();
    private static boolean eventBusy;
    private static final RigBonePoseEvent BONE_EVENT = new RigBonePoseEvent();
    private static boolean boneBusy;
    private static final RigHandFrame FRAME = new RigHandFrame();
    private static final Matrix4f HAND = new Matrix4f();

    private RigPose() {
    }

    /** Registers a permanent listener on the game bus; from then on the event fires every frame for every humanoid. */
    public static synchronized void listen(Consumer<RigPoseEvent> listener) {
        NeoForge.EVENT_BUS.addListener(RigPoseEvent.class, listener);
        listeners++;
        refresh();
    }

    /** As {@link #listen(Consumer)} for another rig event, e.g. {@code RigBonePoseEvent.class} (bone chain part 3). */
    public static synchronized <T extends net.neoforged.bus.api.Event> void listen(Class<T> type, Consumer<T> listener) {
        NeoForge.EVENT_BUS.addListener(type, listener);
        listeners++;
        refresh();
    }

    /** Marks a pose source active: the event fires while any source is active. Idempotent per source. */
    public static void activate(Object source) {
        if (SOURCES.add(source)) refresh();
    }

    public static void deactivate(Object source) {
        if (SOURCES.remove(source)) refresh();
    }

    /** True while the event fires (a listener from {@link #listen} or an active source). */
    public static boolean firing() {
        return firing;
    }

    private static synchronized void refresh() {
        firing = listeners > 0 || !SOURCES.isEmpty();
    }

    // ---- hooks (called from the mixins) ----

    /** After {@code setupAnim} in {@code LivingEntityRenderer.render}. */
    public static void afterSetupAnim(EntityModel<?> model, LivingEntity entity, float partialTick, com.mojang.blaze3d.vertex.PoseStack stack) {
        if (EmfStepAside.animated(model)) return; // council P8: EMF animates this model, so the hinge layer poses nothing on it (soft dependency, constant false without EMF)
        if (!dev.movingcastle.castlelib.client.anim.AnimBench.ON) { // part E: the bench off costs this one boolean test
            afterSetupAnimBody(model, entity, partialTick, stack);
            if (model instanceof HumanoidModel<?> hm) RigHeadEyeRecord.capture(hm, entity, partialTick, stack); // the own camera follows the drawn head
            return;
        }
        long t0 = System.nanoTime();
        afterSetupAnimBody(model, entity, partialTick, stack);
        if (model instanceof HumanoidModel<?> hm) RigHeadEyeRecord.capture(hm, entity, partialTick, stack);
        dev.movingcastle.castlelib.client.anim.AnimBench.rig(System.nanoTime() - t0, model instanceof HumanoidModel<?>);
    }

    /**
     * Vanilla's {@code poseBlockingArm} raises the straight arm forward (the plate edge-on); while a living entity blocks with a forearm-held item
     * (mobs included, USER decisions.md:818) the blocking arm takes {@link RigHold#BLOCK_ARM_DEG} after vanilla's pose. Idle: one flag read
     * ({@code isUsingItem}); nothing with no hinged arm (Castle Lib layers off) so vanilla's pose stays.
     */
    private static void poseBlockingForearm(HumanoidModel<?> hm, LivingEntity entity) {
        if (!entity.isUsingItem() || !RigLayers.active()) return;
        ItemStack used = entity.getUseItem();
        if (!used.canPerformAction(net.neoforged.neoforge.common.ItemAbilities.SHIELD_BLOCK) || !RigHoldTable.holdFor(used).forearm()) return;
        boolean right = (entity.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND ? entity.getMainArm() : entity.getMainArm().getOpposite()) == HumanoidArm.RIGHT;
        ModelPart arm = right ? hm.rightArm : hm.leftArm;
        RigPart rp = (RigPart) (Object) arm;
        if (chainOf(arm) == null) return; // not a hinged cube: vanilla's pose stays
        float s = right ? -1F : 1F;
        arm.xRot = (float) Math.toRadians(RigHold.BLOCK_ARM_DEG[0]);
        arm.yRot = (float) Math.toRadians(RigHold.BLOCK_ARM_DEG[1]) * s;
        arm.zRot = (float) Math.toRadians(RigHold.BLOCK_ARM_DEG[2]) * s;
        RigBaseState.bobGone(right);
        rp.castlelib$setHinge(0, (float) Math.toRadians(RigHold.BLOCK_ARM_DEG[3]), 0F, 0F);
        if (hm instanceof PlayerModel<?> p) {
            ModelPart sleeve = right ? p.rightSleeve : p.leftSleeve;
            sleeve.copyFrom(arm);
            ((RigPart) (Object) sleeve).castlelib$copyHinges(rp);
        }
    }

    private static final RigPoseEvent CARRY_EVENT = new RigPoseEvent();

    /**
     * PROVISIONAL(trident-carry-pose) (lq-406 G2c, chief call 2026-12-04, USER decisions.md:809, :811, :818): one pose source for both views. While a living
     * entity carries a stack whose class has an own-view carry pose ({@link RigOwnCarryTable}; shipped: the trident), in hand and neither swinging nor using it
     * (the throw wind-up keeps vanilla's raised pose), the third-person arm takes that pose's joints, written like the own view writes them (same rows, the
     * same clamps, shoulder glide and rolls), without the own view's 3 px forward push (the true body). Mobs included. Idle cost: two empty-hand tests.
     */
    private static void poseCarriedItem(HumanoidModel<?> hm, LivingEntity entity, float partialTick) {
        ItemStack main = entity.getMainHandItem(), off = entity.getOffhandItem();
        if (main.isEmpty() && off.isEmpty()) return;
        if (!RigLayers.active()) return;
        // G2d: a raised pose of the model's own wins (any use, aggressive zombie-family arms; crossbow/bow/throw/block/spyglass arm poses are checked per arm below)
        if (entity.isUsingItem()) return;
        if (hm instanceof net.minecraft.client.model.AbstractZombieModel<?> zm && zombieAggressive(zm, entity)) return;
        for (net.minecraft.world.InteractionHand hand : net.minecraft.world.InteractionHand.values()) {
            ItemStack stack = hand == net.minecraft.world.InteractionHand.MAIN_HAND ? main : off;
            if (stack.isEmpty()) continue;
            RigOwnCarryTable.Carry carry = RigOwnCarryTable.carryFor(stack);
            if (carry == null) continue;
            if (!RigOwnCarryPose.carryingThird(entity.swinging && entity.swingingArm == hand, entity.isUsingItem() && entity.getUsedItemHand() == hand)) continue;
            boolean right = (hand == net.minecraft.world.InteractionHand.MAIN_HAND ? entity.getMainArm() : entity.getMainArm().getOpposite()) == HumanoidArm.RIGHT;
            ModelPart arm = right ? hm.rightArm : hm.leftArm;
            if (chainOf(arm) == null) continue; // not a hinged cube: vanilla's pose stays
            if (!RigOwnCarryPose.restArmPose(right ? hm.rightArmPose : hm.leftArmPose)) continue;
            RigOwnCarryTable.Solved solved = carry.forArm(!right);
            if (solved == null) continue;
            RigBaseState.carried(right); // round 2, R4: an absolute pose, the base's arm rows yield on it (as on an arm vanilla poses)
            RigPoseEvent e = CARRY_EVENT;
            e.reset(hm, entity, partialTick, false, RigJointsReloader.current());
            try {
                RigOwnCarry.apply(solved.rows(), e);
                if (e.written() != 0L) RigPoseLimits.apply(e.joints(), e, e.written(), !entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).isEmpty());
                e.applyShoulderGlide();
                e.applyRolls();
            } finally {
                e.release();
            }
            // G2d: the walk swing and idle bob of vanilla's setupAnim, from the same inputs, ride on the rest pose
            float ls = entity.walkAnimation.position(partialTick), amt = Math.min(entity.walkAnimation.speed(partialTick), 1F);
            if (entity.isBaby()) ls *= 3F;
            float age = entity.tickCount + partialTick;
            arm.xRot += RigOwnCarryPose.walkSwing(ls, amt, right, entity.getFallFlyingTicks() > 4 ? (float) entity.getDeltaMovement().lengthSqr() / 0.2F : 1F)
                    + RigOwnCarryPose.bobX(age, right);
            arm.zRot += RigOwnCarryPose.bobZ(age, right);
            if (hm instanceof PlayerModel<?> p) {
                ModelPart sleeve = right ? p.rightSleeve : p.leftSleeve;
                sleeve.copyFrom(arm);
                ((RigPart) (Object) sleeve).castlelib$copyHinges((RigPart) (Object) arm);
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean zombieAggressive(net.minecraft.client.model.AbstractZombieModel zm, LivingEntity entity) {
        return entity instanceof net.minecraft.world.entity.monster.Monster m && zm.isAggressive(m);
    }

    /** True while {@code RigChain}'s bend_x override is set for the entity being drawn (the lean's own spine split). */
    private static boolean spineOverridden;

    private static void afterSetupAnimBody(EntityModel<?> model, LivingEntity entity, float partialTick, com.mojang.blaze3d.vertex.PoseStack stack) {
        RollView.begin(); // DECIDED(roll-look-solve-aside, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): a flagged clip (the rolls) notes its weights while this pass poses
        RigGroundFlag.begin(); // DECIDED(roll-root-carries-ground, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)), DECIDED(cycle-root-carries-ground, USER 2026-12-12, It passes): clips that carry their own height note their weights
        if (model instanceof PlayerModel<?> leaner) RigLookLean.apply(leaner, entity, partialTick, stack); // lq-440 E, PROVISIONAL(look-down-lean): before the poses, so they work in the trunk's frame
        // canon T4 part A: the lean's Blender source was solved with its own spine split; it holds for this entity's whole draw (to endDraw), the table's 5:4:3 for every other
        if (RigLookLean.leaning(entity.getId())) {
            dev.movingcastle.castlelib.rig.math.RigChain.setBendXOverride(dev.movingcastle.castlelib.rig.RigLean.bendShares());
            spineOverridden = true;
        } else if (spineOverridden) {
            dev.movingcastle.castlelib.rig.math.RigChain.setBendXOverride(null);
            spineOverridden = false;
        }
        RigBaseState.begin(entity.tickCount + partialTick); // PROVISIONAL(idle-is-the-base): the bob vanilla added is read by the base pass, less an arm poseBlockingForearm overwrites
        if (model instanceof HumanoidModel<?> blocker) {
            poseBlockingForearm(blocker, entity);
            poseCarriedItem(blocker, entity, partialTick); // PROVISIONAL(trident-carry-pose)
            RigLookLean.arms(blocker); // lq-440 E: under a lean the arms keep their place in the world
        }
        RigMeshCache.drawing(entity.getId());
        if (dev.movingcastle.castlelib.client.anim.AnimStateRows.ON) dev.movingcastle.castlelib.client.anim.AnimStateRows.watch(entity, false, partialTick); // lq-214: state rows start their clips here, before `firing` is read
        if (model instanceof PlayerModel<?> sneaker) dev.movingcastle.castlelib.client.anim.SneakWalk.watch(entity, partialTick, stack, sneaker); // canon T4 part B, PROVISIONAL(sneak-walk): before `firing` is read, so its pose source is active in time
        boolean fire = firing, dbg = RigDebug.isActive();
        if (!fire && !dbg) {
            // smooth joints part 6: the seats are on for every player in every animation, ahead of the firing gate
            if (model instanceof HumanoidModel<?> plain && RigLayers.active()) RigSeats.apply(plain, entity, false, false);
            return;
        }
        if (!(model instanceof HumanoidModel<?> hm)) {
            if (fire) postBone(model, entity, partialTick); // bone chain part 3: skeleton layers
            return;
        }
        boolean player = hm instanceof PlayerModel<?>;
        boolean slim = player && ((RigPlayerModel) hm).castlelib$slim();
        // lq-292: the guard's one case is a held item through the own head; empty hands pay only the stack checks
        boolean guard = selfCollision && !hm.young && HeldItemGate.any(entity);
        if (guard) snapshot(hm, VANILLA);
        LOOK_VANILLA[0] = hm.head.xRot; // twist chain A2: the head as setupAnim left it is the look
        LOOK_VANILLA[1] = hm.head.yRot;
        LOOK_VANILLA[2] = hm.head.zRot;
        postLegs = false;
        guardLive = guard; // PROVISIONAL(idle-is-the-base) round 2 R5: the base pass re-takes the guard's reference (rebaseGuard)
        boolean posed = fire && post(hm, entity, partialTick, false);
        guardLive = false;
        // DECIDED(roll-look-solve-aside, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): the head's bow (the pivot the look drives) is worth the look solve's share, the way the solve is: a recorded head
        // does not ride a bowed pivot mid-roll. Idle: one field read (the weight is 1 when no flagged clip plays).
        if (posed && player) {
            double lw = RollView.lookWeight();
            if (lw < 1.0) RigEyeHead.scaleBow((PlayerModel<?>) hm, entity, lw);
        }
        float yaw = 0F;
        if (fire) {
            // lq-197 part 2: a cast pose's body turn about the feet = vanilla's body rotation (YP in the flipped frame adds to yBodyRot)
            yaw = RigPoses.takeBodyYaw();
            if (yaw != 0F && stack == null) yaw = 0F;
            if (posed && RigLook.stanceGated(entity)) yaw = passToBack(hm, yaw, RigLook.noTrunkTurn(entity)); // twist chain A2 (4.3)
        }
        // twist chain A2: a Castle Lib trunk turn replaces vanilla's attack swing turn (the trunk must not turn twice)
        // PROVISIONAL(idle-is-the-base): only a non-base waist write (or the stance yaw) takes vanilla's swing turn back; the base's waist rows keep it
        if (posed && hm.attackTime > 0F && (yaw != 0F || postWaistNonBase) && trunk(hm, yaw)) undoSwing(hm, guard);
        if (dbg) posed |= RigDebug.onRender(hm, entity, player, slim);
        lookActive = false;
        // twist chain A2 (4.2), widened (PROVISIONAL(head-follows-look)): the head is the look plus the clips' neck offset whenever the body's turn (stance, waist,
        // root) or an offset is in the pose, whatever the clip, so the face, the camera and what others see agree
        boolean faceRule = posed && (trunk(hm, yaw) || (fire && !postHeadCarried && (postHeadAny || (stack != null && rootTurns()))));
        if (faceRule && RollView.lookWeight() <= 0.0) faceRule = false; // DECIDED(roll-look-solve-aside, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): mid-roll the look solve stands aside, the head is the body's
        lookPreSet = false;
        if (faceRule) yaw = keepLook(hm, yaw, entity, stack != null);
        // PROVISIONAL(guard-tests-drawn-head): the guard runs AFTER the look solve, so it tests the head as drawn (LOOK_HEAD, carried by the waist follow), not the
        // head as posed before the look; the debug overrides (onRender, above) still apply before it, afterPose (the dump line) after it
        if (posed && guard && clampSelfCollision(hm, entity, slim) && faceRule) yaw = keepLook(hm, yaw, entity, stack != null); // stage 3 changed the body keepLook read
        if (dbg) RigDebug.afterPose(hm, entity, player, slim);
        if (yaw != 0F && stack != null) {
            stack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(yaw));
            // harness read (lq-197 part 4): the turn and where the model's front points in the world afterwards
            org.joml.Vector3f f = LAST_FRONT.set(0F, 0F, -1F);
            stack.last().pose().transformDirection(f);
            lastBodyYawEntity = entity.getId();
            lastBodyYawDeg = yaw;
        }
        float ground = Float.NaN; // rig review finding 1: the figure comes down when a Castle Lib leg write bends the legs
        if (posed && stack != null && (postLegs || (dbg && RigDebug.legsOverridden(entity)))) {
            ground = groundOffset(hm, entity, partialTick);
            // canon T4 part B fix: the sneak clip's own root shift already stands the figure on the floor (the Blender solve), so the leg-only ground
            // contact would lower it a second time (1.87 px at the base pose); it counts only for the share of the pose that is not the clip
            if (!Float.isNaN(ground) && ground != 0F && dev.movingcastle.castlelib.client.anim.SneakWalk.recordCount() != 0) {
                ground *= 1F - (float) dev.movingcastle.castlelib.client.anim.SneakWalk.weight(entity.getId());
            }
            // canon T4 part A: the same for the canon lean, whose root shift and ankle rows keep the feet planted (the knee's 1 degree and the thigh tilt are in the solve)
            if (!Float.isNaN(ground) && ground != 0F && RigLookLean.leaning(entity.getId())) ground = 0F;
            // DECIDED(roll-root-carries-ground, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)), DECIDED(cycle-root-carries-ground, USER 2026-12-12, It passes) (0.9.6.6): a clip with "root_carries_ground" (the rolls, the sprint
            // cycles) solved its root.shift_y with no leg contact, so the contact counts only for the share of the pose that is not such a clip
            if (!Float.isNaN(ground) && ground != 0F) ground = RigGroundFlag.scale(ground, RigGroundFlag.share());
            if (!Float.isNaN(ground) && ground != 0F) stack.translate(0.0, ground / 16.0, 0.0);
        }
        lastGroundId = entity.getId();
        lastGroundPx = ground;
        if (fire && stack != null && postRootAny) applyRoot(stack, entity); // animation batch 0: the root, after the ground offset
        else if (lastRootId == entity.getId()) lastRootId = -1;
        if (posed) {
            followWaist(hm);
            finish(hm, player);
            if (faceRule && lookActive && entity == Minecraft.getInstance().player) captureFace(hm, yaw);
        }
        if (RigLayers.active()) RigSeats.apply(hm, entity, posed, saved > 0 && SAVED_MODEL[saved - 1] == hm);
        if (posed && (dev.movingcastle.castlelib.client.anim.SneakWalk.recordCount() != 0 || RigLookLean.leaningCount() != 0)) captureDrawn(hm, entity);
        if (dbg) RigDebug.endPose(hm, entity); // the dump line's closing members (root, hand, swing): dump only, draws nothing
    }

    /**
     * Canon T4 part A (debug read): the eye the DRAWN head puts, from {@link #lastDrawn} and {@link #lastRoot}, in the neck frame of
     * {@code RigLean.carry} (px, x right, y up, z forward, origin the upright figure's neck pivot) into {@code out}; false when {@code entity} was not
     * captured. The head part's pivot and pitch after every hook, its level eye {@code EYE_UP_PX} above the pivot, then the root (pitch about the hip,
     * shifts). Head yaw is ignored (the harness looks straight ahead).
     */
    public static boolean drawnEyePx(net.minecraft.world.entity.Entity entity, float[] out) {
        float[] d = lastDrawn(entity);
        if (d == null) return false;
        double a = d[3], c = Math.cos(a), s = Math.sin(a), e = dev.movingcastle.castlelib.rig.RigEye.EYE_UP_PX;
        double x = d[0], y = d[1] - e * c, z = d[2] - e * s; // model space: y down, z back; the eye is e above the pivot
        float[] r = lastRoot(entity);
        double sx = 0, sy = 0, sz = 0;
        if (r != null) {
            double hy = dev.movingcastle.castlelib.rig.math.RigRootMath.HIP_Y_PX, yy = y - hy;
            double rr = Math.toRadians(-r[5]), x1 = Math.cos(rr) * x - Math.sin(rr) * yy, y1 = Math.sin(rr) * x + Math.cos(rr) * yy; // roll about z, pitch about x, yaw about y
            double pr = Math.toRadians(r[4]), y2 = Math.cos(pr) * y1 - Math.sin(pr) * z, z2 = Math.sin(pr) * y1 + Math.cos(pr) * z;
            double yr = Math.toRadians(r[3]);
            x = Math.cos(yr) * x1 + Math.sin(yr) * z2;
            z = -Math.sin(yr) * x1 + Math.cos(yr) * z2;
            y = y2 + hy;
            sx = r[0];
            sy = r[1];
            sz = r[2];
        }
        out[0] = (float) -(x - sx);
        out[1] = (float) -(y - sy);
        out[2] = (float) -(z - sz);
        return true;
    }

    // ---- canon T4 part B fix round 2: the pose as drawn, after every hook (debug read, only while a sneak record exists) ----

    private static final float[] DRAWN = new float[40];
    private static int drawnId = -1;

    /**
     * The drawn part poses of {@code entity}'s last frame, after every hook: head, body, right leg, left leg, each x y z xRot yRot (px, radians), then the
     * body's hinge triplet and the right leg's two hinge triplets (radians), or null. Render thread; harness and test read.
     */
    public static float[] lastDrawn(net.minecraft.world.entity.Entity entity) {
        return entity.getId() == drawnId ? DRAWN : null;
    }

    private static void captureDrawn(HumanoidModel<?> hm, LivingEntity entity) {
        ModelPart[] ps = {hm.head, hm.body, hm.rightLeg, hm.leftLeg};
        for (int i = 0; i < 4; i++) {
            ModelPart p = ps[i];
            DRAWN[i * 5] = p.x;
            DRAWN[i * 5 + 1] = p.y;
            DRAWN[i * 5 + 2] = p.z;
            DRAWN[i * 5 + 3] = p.xRot;
            DRAWN[i * 5 + 4] = p.yRot;
        }
        float[] hb = ((RigPart) (Object) hm.body).castlelib$hinges();
        float[] hl = ((RigPart) (Object) hm.rightLeg).castlelib$hinges();
        for (int i = 0; i < 3; i++) DRAWN[20 + i] = hb != null && hb.length > i ? hb[i] : 0F;
        for (int i = 0; i < 6; i++) DRAWN[23 + i] = hl != null && hl.length > i ? hl[i] : 0F;
        drawnId = entity.getId();
    }

    // ---- animation batch 0 part B: the root ----

    private static boolean postRootAny;
    private static final float[] POST_ROOT = new float[6];
    private static final boolean[] POST_HIP = new boolean[1];
    /** Part F: the base pass's root rotation (yaw, pitch, roll, radians) and a scratch for its hip-to-feet shift. */
    private static final float[] POST_BASE_ROOT = new float[3];
    private static final float[] BASE_SHIFT = new float[3];
    private static final org.joml.Matrix4f ROOT_M = new org.joml.Matrix4f();
    private static final org.joml.Matrix3f ROOT_N = new org.joml.Matrix3f();
    private static int lastRootId = -1;
    private static final float[] LAST_ROOT = new float[6];

    /** One compare for a zero root; otherwise one matrix multiply on the stack ({@code RigRootMath}: pivot, rotation, then shift). */
    private static void applyRoot(com.mojang.blaze3d.vertex.PoseStack stack, LivingEntity entity) {
        if (dev.movingcastle.castlelib.rig.math.RigRootMath.isZero(POST_ROOT)) {
            if (lastRootId == entity.getId()) lastRootId = -1;
            return;
        }
        dev.movingcastle.castlelib.rig.math.RigRootMath.fromChannels(POST_ROOT, POST_HIP[0], POST_BASE_ROOT, BASE_SHIFT, ROOT_M);
        com.mojang.blaze3d.vertex.PoseStack.Pose top = stack.last();
        top.pose().mul(ROOT_M);
        top.normal().mul(dev.movingcastle.castlelib.rig.math.RigRootMath.normal(ROOT_M, ROOT_N));
        lastRootId = entity.getId();
        System.arraycopy(POST_ROOT, 0, LAST_ROOT, 0, 6);
        for (int i = 3; i < 6; i++) LAST_ROOT[i] = (float) Math.toDegrees(LAST_ROOT[i]);
    }

    /**
     * Debug read (harness, tests): the six root values drawn on {@code entity} in its last frame (shift x, y, z in px;
     * yaw, pitch, roll in degrees, before the hitbox clamp), or null when no root was applied. Render thread.
     */
    public static float[] lastRoot(net.minecraft.world.entity.Entity entity) {
        return entity.getId() == lastRootId ? LAST_ROOT : null;
    }

    // ---- rig review finding 1: ground contact ----

    /** Bits of the two leg parts (4, 5) in a {@link RigPoseLimits#bit} written mask. */
    private static final long LEG_BITS = ((1L << 18) - 1L) << 36;
    private static boolean postLegs;
    /** PROVISIONAL(idle-is-the-base): the waist rows (body part, all nine channels) a non-base writer wrote this pass: the swing undo's trigger beside the stance yaw. */
    private static final long WAIST_BITS = ((1L << 9) - 1L) << 9;
    private static boolean postWaistNonBase;
    private static int lastGroundId = -1;
    private static float lastGroundPx = Float.NaN;

    /**
     * Debug read (harness, tests): the px {@code entity}'s figure was lowered in its last frame by the ground contact
     * (negative = raised), 0 for straight legs, NaN when it was not applied. Render thread.
     */
    public static float lastGroundOffset(net.minecraft.world.entity.Entity entity) {
        return entity.getId() == lastGroundId ? lastGroundPx : Float.NaN;
    }

    /** NaN = not applicable (passenger, asleep, gliding, swimming, another pose, no leg chains). */
    private static float groundOffset(HumanoidModel<?> hm, LivingEntity entity, float partialTick) {
        if (entity.isPassenger() || entity.isSleeping() || entity.isFallFlying() || entity.isVisuallySwimming()) return Float.NaN;
        net.minecraft.world.entity.Pose pose = entity.getPose();
        if (pose != net.minecraft.world.entity.Pose.STANDING && pose != net.minecraft.world.entity.Pose.CROUCHING) return Float.NaN;
        if (!RigLayers.active()) return Float.NaN;
        RigChain r = chainOf(hm.rightLeg), l = chainOf(hm.leftLeg);
        if (r == null || l == null || r.hingeCount() < 2 || l.hingeCount() < 2) return Float.NaN;
        int free = RigPoses.freeFoot(entity, partialTick);
        float lr = free == 1 ? Float.NaN : lowest(r, hm.rightLeg);
        float ll = free == 2 ? Float.NaN : lowest(l, hm.leftLeg);
        return dev.movingcastle.castlelib.rig.math.RigGroundMath.offset(dev.movingcastle.castlelib.rig.math.RigGroundMath.reference(r, hm.rightLeg.y), lr, ll);
    }

    private static float lowest(RigChain chain, ModelPart leg) {
        return dev.movingcastle.castlelib.rig.math.RigGroundMath.lowest(chain, leg.y, leg.xRot, leg.yRot, leg.zRot,
                ((RigPart) (Object) leg).castlelib$hinges(), 0);
    }

    // ---- round 2 part C (dump only): the soles ----

    /** Dump only: {@code "head_offset"} (the clips' neck offset of this pass, degrees x y z, as the probe line prints it) and {@code "stance"} (the stance yaw, degrees). */
    static void appendHeadOffset(StringBuilder b) {
        b.append(", \"head_offset\": [").append(Math.toDegrees(POST_HEAD[0])).append(", ").append(Math.toDegrees(POST_HEAD[1])).append(", ")
                .append(Math.toDegrees(POST_HEAD[2])).append("], \"stance\": ").append(faceYaw);
    }

    private static final float[] SOLE_WORK = new float[dev.movingcastle.castlelib.rig.math.RigMath.WORK_SIZE];
    private static final float[] SOLE_M16 = new float[16];
    private static final float[] SOLE_HINGES = new float[6];
    private static final org.joml.Matrix4f SOLE_PART = new org.joml.Matrix4f();
    private static final org.joml.Matrix4f SOLE_ROOT = new org.joml.Matrix4f();
    private static final org.joml.Vector3f SOLE_P = new org.joml.Vector3f();

    /**
     * The dump member {@code "soles"}: per foot ({@code right}, {@code left}) the lowest corner of the drawn foot box (the leg chain's last segment: ankle plane to the
     * cube's end, x and z grown by {@code FOOT_GROW}; the taper's inset is not counted) after the whole pose: knee and ankle hinges through {@code RigMath.farFrame}, the
     * leg part's angles and pivot, then the root matrix of this pass (when one was applied) and the ground offset the figure was lowered by. {@code px_above_ground}:
     * the ground plane is model y 24.016 (the renderer's translate of -1.501 blocks), y up; {@code corner}: heel (the back, +z side of the box) or toe (front), left or
     * right of the foot's own box, with x min or max side. Only while the dump is on; allocates only the text. Called from {@code RigDebug.endPose}.
     */
    static void appendSoles(StringBuilder b, HumanoidModel<?> hm, LivingEntity entity) {
        b.append(", \"soles\": {");
        boolean rootOn = lastRootId == entity.getId() && !dev.movingcastle.castlelib.rig.math.RigRootMath.isZero(POST_ROOT);
        if (rootOn) dev.movingcastle.castlelib.rig.math.RigRootMath.fromChannels(POST_ROOT, POST_HIP[0], POST_BASE_ROOT, BASE_SHIFT, SOLE_ROOT);
        float ground = lastGroundId == entity.getId() && !Float.isNaN(lastGroundPx) ? lastGroundPx : 0F;
        for (int side = 0; side < 2; side++) {
            ModelPart leg = side == 0 ? hm.rightLeg : hm.leftLeg;
            if (side > 0) b.append(", ");
            b.append(side == 0 ? "\"right\": " : "\"left\": ");
            RigChain chain = chainOf(leg);
            if (chain == null || chain.hingeCount() < 2) {
                b.append("null");
                continue;
            }
            float[] hinges = ((RigPart) (Object) leg).castlelib$hinges();
            for (int i = 0; i < 6; i++) SOLE_HINGES[i] = hinges == null || i >= hinges.length ? 0F : hinges[i];
            dev.movingcastle.castlelib.rig.math.RigMath.farFrame(chain, 2, SOLE_HINGES, SOLE_M16, SOLE_WORK);
            float[] m = SOLE_M16;
            SOLE_PART.identity().rotateZYX(leg.zRot, leg.yRot, leg.xRot);
            float y0 = chain.hingeY(1), y1 = chain.maxY, g = dev.movingcastle.castlelib.rig.math.RigGroundMath.FOOT_GROW;
            float best = Float.NEGATIVE_INFINITY;
            int bestI = 0;
            for (int i = 0; i < 8; i++) {
                float x = (i & 4) == 0 ? chain.minX - g : chain.maxX + g;
                float y = (i & 2) == 0 ? y0 : y1;
                float z = (i & 1) == 0 ? chain.minZ - g : chain.maxZ + g;
                SOLE_P.set(m[0] * x + m[4] * y + m[8] * z + m[12], m[1] * x + m[5] * y + m[9] * z + m[13], m[2] * x + m[6] * y + m[10] * z + m[14]);
                SOLE_PART.transformPosition(SOLE_P);
                SOLE_P.add(leg.x, leg.y, leg.z);
                if (rootOn) {
                    SOLE_P.div(16F);
                    SOLE_ROOT.transformPosition(SOLE_P);
                    SOLE_P.mul(16F);
                }
                float ty = SOLE_P.y + ground;
                if (ty > best) {
                    best = ty;
                    bestI = i;
                }
            }
            b.append("{\"px_above_ground\": ").append(Math.round((24.016F - best) * 10000F) / 10000F).append(", \"corner\": \"")
                    .append((bestI & 1) != 0 ? "heel" : "toe").append((bestI & 4) != 0 ? "_xmax" : "_xmin").append("\"}");
        }
        b.append('}');
    }

    // ---- rig lq-49: self-collision clamp ----

    private static volatile boolean selfCollision = true;
    private static final RigSelfCollision SELF = new RigSelfCollision();
    private static final RigSelfCollision.Shape SHAPE = new RigSelfCollision.Shape();
    private static final float[] VANILLA = new float[RigSelfCollision.STATE];
    private static final float[] POSED = new float[RigSelfCollision.STATE];
    private static final float[] BLEND = new float[RigSelfCollision.STATE];
    private static final float[] HEAD_BOX = new float[6];
    /** Armour growth, LayerDefinitions.OUTER_ARMOR_DEFORMATION / INNER_ARMOR_DEFORMATION (21.1, :116-117). */
    private static final float OUTER_ARMOUR = 1.0F, INNER_ARMOUR = 0.5F;

    /**
     * Switches the self-collision clamp (default on): while on, a third-person pose that Castle Lib's sources add is
     * blended back toward the vanilla pose just far enough that the held item and the forearms stay out of the head, the
     * upper body (armour included) and the other arm. Vanilla and other mods' poses are never changed (rule R3); first
     * person is never clamped.
     */
    public static void setSelfCollision(boolean on) {
        selfCollision = on;
        if (!on) SELF.clearCache();
    }

    /** Drops the per-entity clamp cache (logout: a new world reuses entity ids). */
    public static void clearSelfCollisionCache() {
        SELF.clearCache();
    }

    public static boolean selfCollision() {
        return selfCollision;
    }

    /**
     * Debug read (harness): the blend scale of {@code entity}'s last clamped third-person frame, 1 = the pose as the
     * sources set it, below 1 = blended back toward vanilla; 1 when the entity was never posed. Render thread.
     */
    public static float lastCollisionScale(net.minecraft.world.entity.Entity entity) {
        return SELF.last(entity.getId());
    }

    /**
     * Debug read (harness, fix tight boxes): the pair that limited {@link #lastCollisionScale}, such as
     * {@code "item_r/head"}, {@code "forearm_r/body"} or {@code "item_l/arm_r"}; {@code ""} when s = 1. Render thread.
     */
    public static String lastCollisionPair(net.minecraft.world.entity.Entity entity) {
        return SELF.lastPair(entity.getId());
    }

    private static final org.joml.Vector3f LAST_FRONT = new org.joml.Vector3f();
    private static int lastBodyYawEntity = -1;
    private static float lastBodyYawDeg;

    /**
     * Debug read (harness, lq-197 part 4): {@code {turn degrees, world front x, y, z}} of the model after the last cast body
     * turn of {@code entity} (the model's front is its local -z, as vanilla's face cubes), or null when that entity was not
     * the last turned. Render thread.
     */
    public static float[] lastBodyTurn(net.minecraft.world.entity.Entity entity) {
        if (entity.getId() != lastBodyYawEntity) return null;
        return new float[] {lastBodyYawDeg, LAST_FRONT.x, LAST_FRONT.y, LAST_FRONT.z};
    }

    /** Debug read (lq-107): the stage of the last clamp: "" posed, "R1"/"L2" arm hinges/shoulder, "whole" = stage 3. */
    public static String lastCollisionStage(net.minecraft.world.entity.Entity entity) {
        return SELF.lastStage(entity.getId());
    }

    /** Debug read (lq-107): frames (cache hits included) whose clamp used stage 3, the whole blend. */
    public static int collisionStage3Count() {
        return SELF.stage3Frames();
    }

    private static int OVER_ID = Integer.MIN_VALUE;
    private static String OVER = "";

    /** Debug read (guard table): the pairs over their allowed depth at the last full pose of {@code entity}, as {@code pair d=.. a=.. b=..;} text ("" none). */
    public static String lastCollisionOver(net.minecraft.world.entity.Entity entity) {
        return entity.getId() == OVER_ID ? OVER : "";
    }

    private static final float[][] NO_ITEM_BOXES = {new float[0], new float[0]};
    private static int ITEM_BOXES_ID = Integer.MIN_VALUE;
    private static float[][] ITEM_BOXES = NO_ITEM_BOXES;

    /**
     * Debug read (fix 2): {@code entity}'s held-item boxes as drawn in its last clamped third-person frame, in the model
     * root frame (px, y down), as {@code {right, left}}, each {@code 12 * k} floats (centre, then three half-edge
     * vectors). Filled only while {@link RigDebug} is active and for the last entity clamped; else two empty arrays.
     * Render thread.
     */
    public static float[][] lastItemBoxes(net.minecraft.world.entity.Entity entity) {
        return entity.getId() == ITEM_BOXES_ID ? ITEM_BOXES : NO_ITEM_BOXES;
    }

    private static boolean guardLive;

    /**
     * PROVISIONAL(idle-is-the-base) round 2, R5: called by {@link RigPoseEvent#baseWriting} when the base pass ends. The base's writes are on the model parts at once
     * ({@code RigPoseEvent.channel}), so the guard's reference (what is under every other writer) is taken again here and includes the base. Only while this pass's
     * guard is live (set around {@code post} in the render hook); no base, no call, no extra snapshot. The head's {@code LOOK_VANILLA} stays (the base has no head rows).
     */
    static void rebaseGuard(HumanoidModel<?> m) {
        if (guardLive) snapshot(m, VANILLA);
    }

    private static void snapshot(HumanoidModel<?> m, float[] out) {
        read(m.head, out, RigSelfCollision.HEAD);
        read(m.body, out, RigSelfCollision.BODY);
        read(m.rightArm, out, RigSelfCollision.RIGHT);
        read(m.leftArm, out, RigSelfCollision.LEFT);
    }

    private static void read(ModelPart p, float[] out, int part) {
        int o = part * RigSelfCollision.PART;
        out[o] = p.x;
        out[o + 1] = p.y;
        out[o + 2] = p.z;
        out[o + 3] = p.xRot;
        out[o + 4] = p.yRot;
        out[o + 5] = p.zRot;
        float[] h = ((RigPart) (Object) p).castlelib$hinges();
        for (int i = 0; i < 9; i++) out[o + 6 + i] = h != null && i < h.length ? h[i] : 0F;
    }

    private static void write(ModelPart p, float[] in, int part) {
        int o = part * RigSelfCollision.PART;
        p.x = in[o];
        p.y = in[o + 1];
        p.z = in[o + 2];
        p.xRot = in[o + 3];
        p.yRot = in[o + 4];
        p.zRot = in[o + 5];
        RigPart rp = (RigPart) (Object) p;
        if (rp.castlelib$hinges() != null) {
            for (int i = 0; i < RigHingeTable.BASE_HINGES; i++) {
                rp.castlelib$setHinge(i, in[o + 6 + 3 * i], in[o + 7 + 3 * i], in[o + 8 + 3 * i]);
            }
        }
    }

    private static final float[] HEAD_ROT_POSED = new float[3];

    /**
     * After the pose sources, the debug overrides and the look solve, before the waist follow: blends back what would collide. Returns true when the
     * result was the whole blend (stage 3: the body changed, so the caller solves the look again). When the look rule is on ({@code lookActive}) the head
     * is tested as drawn: its pre-follow angles are {@code LOOK_HEAD} (what {@link #followWaist} puts through the waist follow), not the posed ones.
     */
    private static boolean clampSelfCollision(HumanoidModel<?> m, LivingEntity entity, boolean slim) {
        snapshot(m, POSED);
        int ho = RigSelfCollision.HEAD * RigSelfCollision.PART + 3;
        boolean drawnHead = lookActive;
        if (drawnHead) {
            for (int i = 0; i < 3; i++) {
                HEAD_ROT_POSED[i] = POSED[ho + i];
                POSED[ho + i] = LOOK_HEAD[i];
            }
        }
        RigSelfCollision.Shape sh = SHAPE;
        sh.clear();
        int extra = System.identityHashCode(m);
        ModelPart.Cube head = firstCube(m.head);
        if (head != null) {
            HEAD_BOX[0] = head.minX;
            HEAD_BOX[1] = head.minY;
            HEAD_BOX[2] = head.minZ;
            HEAD_BOX[3] = head.maxX;
            HEAD_BOX[4] = head.maxY;
            HEAD_BOX[5] = head.maxZ;
            sh.headBox = HEAD_BOX;
        }
        sh.bodyChain = chainOf(m.body);
        sh.hasBody = box(m.body, sh.bodyBox);
        sh.rightChain = chainOf(m.rightArm);
        sh.hasRight = box(m.rightArm, sh.rightBox);
        sh.leftChain = chainOf(m.leftArm);
        sh.hasLeft = box(m.leftArm, sh.leftBox);
        if (slim) {
            sh.rightShift = 0.5F; // PlayerModel.translateToHand :177-179
            sh.leftShift = -0.5F;
        }
        // armour: HumanoidArmorLayer draws a slot only for an ArmorItem of that slot (:70-72); chest = body + arms
        // (outer), legs = body + legs (inner), head = head + hat (outer) (setPartVisibility :103-117)
        if (armour(entity, net.minecraft.world.entity.EquipmentSlot.HEAD)) sh.headGrow = OUTER_ARMOUR;
        if (armour(entity, net.minecraft.world.entity.EquipmentSlot.CHEST)) {
            sh.bodyGrow = OUTER_ARMOUR;
            sh.armGrow = OUTER_ARMOUR;
        } else if (armour(entity, net.minecraft.world.entity.EquipmentSlot.LEGS)) {
            sh.bodyGrow = INNER_ARMOUR;
        }
        extra = 31 * extra + Float.floatToIntBits(sh.headGrow) * 7 + Float.floatToIntBits(sh.bodyGrow) * 3
                + Float.floatToIntBits(sh.armGrow);
        // the held items, as ItemInHandLayer.render picks them (:38-40)
        boolean mainRight = entity.getMainArm() == HumanoidArm.RIGHT;
        ItemStack right = mainRight ? entity.getMainHandItem() : entity.getOffhandItem();
        ItemStack left = mainRight ? entity.getOffhandItem() : entity.getMainHandItem();
        extra = 31 * extra + item(entity, right, HumanoidArm.RIGHT, sh);
        extra = 31 * extra + item(entity, left, HumanoidArm.LEFT, sh);
        int hash = RigSelfCollision.hash(VANILLA, POSED, extra);
        float s = SELF.solveStagedCached(entity.getId(), hash, sh, VANILLA, POSED, BLEND); // lq-107: staged, arm only
        if (RigDebug.isActive()) {
            // fix 2 debug read: the item boxes as drawn this frame (only while the debug hooks are on)
            ITEM_BOXES_ID = entity.getId();
            ITEM_BOXES = SELF.itemBoxesOfState(sh, BLEND); // the staged result as drawn (lq-107 triage 1)
            OVER_ID = entity.getId();
            OVER = SELF.debugOver(sh, POSED); // the pairs over their allowed depth at the full pose (d = depth px, a = allowed, b = depth in vanilla)
        }
        if (!SELF.lastClamped()) return false; // not s >= 1: stage 2 at scale 1 reports 1 but still moves the hinges (bone3 triage 1)
        boolean whole = SELF.lastStage(entity.getId()).equals("whole");
        if (drawnHead) {
            // the head's own angles stay the pose's (the look solve owns the drawn ones: followWaist and the re-solve read LOOK_HEAD / these as the neck rows):
            // only the whole blend moves them, toward vanilla by the same scale the solve found
            float k = whole ? s : 1F;
            for (int i = 0; i < 3; i++) BLEND[ho + i] = VANILLA[ho + i] + k * (HEAD_ROT_POSED[i] - VANILLA[ho + i]);
        }
        write(m.head, BLEND, RigSelfCollision.HEAD);
        write(m.body, BLEND, RigSelfCollision.BODY);
        write(m.rightArm, BLEND, RigSelfCollision.RIGHT);
        write(m.leftArm, BLEND, RigSelfCollision.LEFT);
        return whole;
    }

    private static boolean armour(LivingEntity e, net.minecraft.world.entity.EquipmentSlot slot) {
        return e.getItemBySlot(slot).getItem() instanceof net.minecraft.world.item.ArmorItem a && a.getEquipmentSlot() == slot;
    }

    /** Sets the shape's item box for {@code arm}; returns an identity hash of the drawn model (0 = empty). */
    private static int item(LivingEntity entity, ItemStack stack, HumanoidArm arm, RigSelfCollision.Shape sh) {
        // empty, or a scoped spyglass (PlayerItemInHandLayer draws it at the head, :42): no hand item
        if (!HeldItemGate.draws(entity, stack)) return 0;
        net.minecraft.client.resources.model.BakedModel model = RigItemExtent.modelFor(entity, stack, arm);
        float[] box = RigItemExtent.boxFor(model, stack, arm);
        int gripHash = 0;
        if (box != null) {
            // the clip's grip channel turns / slides the item in the fist after the hold (ItemInHandLayerRigMixin): the cached box is in the
            // hold frame, so the drawn box is F * D * F^-1 * box (F = RigHolds.itemFrame, D = the delta); a copy, the cache is not touched
            RigHolds.Hold hold = RigHoldTable.holdFor(stack);
            boolean left = arm == HumanoidArm.LEFT;
            if (dev.movingcastle.castlelib.client.anim.AnimHeldItem.gripDeltaThirdPerson(entity, arm, hold,
                    net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false), GRIP_D)) {
                float[] moved = RigHolds.moveByGrip(box, RigHolds.itemFrame(left, hold), GRIP_D, left ? GRIP_BOX_L : GRIP_BOX_R);
                if (left) GRIP_BOX_L = moved;
                else GRIP_BOX_R = moved;
                box = moved;
                GRIP_D.get(GRIP_M);
                for (int i = 0; i < 16; i++) gripHash = 31 * gripHash + Float.floatToIntBits(GRIP_M[i]);
            }
        }
        if (arm == HumanoidArm.RIGHT) sh.rightItem = box;
        else sh.leftItem = box;
        return box == null ? 0 : System.identityHashCode(model) + gripHash;
    }

    private static final org.joml.Matrix4f GRIP_D = new org.joml.Matrix4f();
    private static final float[] GRIP_M = new float[16];
    private static float[] GRIP_BOX_R = new float[0], GRIP_BOX_L = new float[0];

    private static ModelPart.Cube firstCube(ModelPart part) {
        java.util.List<ModelPart.Cube> cubes = ((ModelPartAccessor) (Object) part).castlelib$cubes();
        return cubes.isEmpty() ? null : cubes.get(0);
    }

    /** The part's limb box: its chain's (RigCube) or its first cube's; false when it has none. */
    private static boolean box(ModelPart part, float[] out) {
        ModelPart.Cube c = null;
        for (ModelPart.Cube k : ((ModelPartAccessor) (Object) part).castlelib$cubes()) {
            if (k instanceof RigCube) {
                c = k;
                break;
            }
        }
        if (c == null) c = firstCube(part);
        if (c == null) return false;
        out[0] = c.minX;
        out[1] = c.minY;
        out[2] = c.minZ;
        out[3] = c.maxX;
        out[4] = c.maxY;
        out[5] = c.maxZ;
        return true;
    }

    // ---- rig P3: head and arms ride the body's upper half ----

    private static final int MAX_SAVED = 4;
    private static final RigWaistFollow FOLLOW = new RigWaistFollow();
    private static final float[] PART = new float[6];
    private static final Object[] SAVED_MODEL = new Object[MAX_SAVED];
    private static final float[][] SAVED = new float[MAX_SAVED][18];
    private static int saved;

    /**
     * Third person only, after the event and the debug overrides: when the body's waist hinge is bent, moves the head and
     * both arms (pivots and angles) with the upper half ({@link RigWaistFollow}); {@link #finish} then re-copies hat and
     * sleeves, armour copies them at {@code copyPropertiesTo}, and {@code translateToHand} reads the moved arm. The legs
     * never follow. Vanilla's setupAnim never resets head.x/z or head.zRot, so the parts' previous state is saved and put
     * back at {@link #endDraw(EntityModel)}.
     */
    private static void followWaist(HumanoidModel<?> m) {
        boolean bent = waistBent(m);
        if (!bent && !lookActive) return;
        if (saved >= MAX_SAVED) return; // nested renders deeper than any vanilla path: draw unfollowed
        ModelPart b = m.body;
        float[] h = ((RigPart) (Object) b).castlelib$hinges();
        boolean moved = FOLLOW.frame(bent ? chainOf(b) : null, h, b.x, b.y, b.z, b.xRot, b.yRot, b.zRot);
        if (!moved && !lookActive) return;
        float[] s = SAVED[saved];
        SAVED_MODEL[saved++] = m;
        follow(m.head, s, 0, lookActive ? LOOK_HEAD : null);
        follow(m.rightArm, s, 6, null);
        follow(m.leftArm, s, 12, null);
    }

    // ---- twist chain A2: the look is kept, the stance turn is gated, the swing is not doubled ----

    private static final float[] LOOK_VANILLA = new float[3], LOOK_POSED = new float[3], LOOK_HEAD = new float[3], LOOK_HINGES = new float[6], LOOK_BODY = new float[6];
    private static final double[] LOOK_STANCE = new double[1];
    private static boolean lookActive;
    /** The yaw and back hinge from before this pass's first look solve (the weight is applied against them once; see keepLook). */
    private static boolean lookPreSet;
    private static float lookPreYaw, lookPreHinge2;

    private static boolean waistBent(HumanoidModel<?> m) {
        float[] h = ((RigPart) (Object) m.body).castlelib$hinges();
        return h != null && (h[0] != 0F || h[1] != 0F || h[2] != 0F) && RigLayers.active();
    }

    /** Spec 4.3: the stance turn of a gated state passes to the back (the waist twist, held in its range); returns the new stance turn, 0. */
    private static float passToBack(HumanoidModel<?> m, float yaw, boolean blocking) {
        float[] h = ((RigPart) (Object) m.body).castlelib$hinges();
        if (h == null || !RigLayers.active()) return 0F;
        if (yaw == 0F && !blocking) return 0F;
        RigLook.Limits lim = RigLook.limits(RigJointsReloader.current());
        ((RigPart) (Object) m.body).castlelib$setHinge(0, h[0], h[1], RigLook.twistAfterGate(blocking, yaw, h[2], lim.twLo(), lim.twHi()));
        return 0F;
    }

    /**
     * Vanilla's attack swing (HumanoidModel.setupAttackAnimation) turns the body and moves the arm pivots: put them back when a
     * trunk turn of ours is on this frame. The guard's vanilla snapshot follows.
     */
    private static void undoSwing(HumanoidModel<?> m, boolean guard) {
        float[] s = SWING;
        RigLook.undoSwing(s);
        m.body.yRot = s[0];
        m.rightArm.x = s[1];
        m.rightArm.z = s[2];
        m.leftArm.x = s[3];
        m.leftArm.z = s[4];
        if (guard) {
            VANILLA[RigSelfCollision.BODY * RigSelfCollision.PART + 4] = s[0];
            VANILLA[RigSelfCollision.RIGHT * RigSelfCollision.PART] = s[1];
            VANILLA[RigSelfCollision.RIGHT * RigSelfCollision.PART + 2] = s[2];
            VANILLA[RigSelfCollision.LEFT * RigSelfCollision.PART] = s[3];
            VANILLA[RigSelfCollision.LEFT * RigSelfCollision.PART + 2] = s[4];
        }
    }

    private static final float[] SWING = new float[5];

    private static boolean trunk(HumanoidModel<?> m, float yaw) {
        return RigLook.trunkTurn(yaw, RigLayers.active() ? ((RigPart) (Object) m.body).castlelib$hinges() : null);
    }

    /** Spec 4.2: solves the head against the world look (cutting the trunk's turn at the neck's limit); returns the stance turn kept. */
    private static float keepLook(HumanoidModel<?> m, float yaw, LivingEntity entity, boolean hasStack) {
        ModelPart b = m.body;
        RigPart rp = (RigPart) (Object) b;
        float[] h = rp.castlelib$hinges();
        boolean bent = waistBent(m);
        for (int i = 0; i < 6; i++) LOOK_HINGES[i] = bent && i < h.length ? h[i] : 0F;
        LOOK_BODY[0] = b.x;
        LOOK_BODY[1] = b.y;
        LOOK_BODY[2] = b.z;
        LOOK_BODY[3] = b.xRot;
        LOOK_BODY[4] = b.yRot;
        LOOK_BODY[5] = b.zRot;
        LOOK_STANCE[0] = yaw;
        LOOK_POSED[0] = m.head.xRot; // the pose's neck rows ride on the look as an offset
        LOOK_POSED[1] = m.head.yRot;
        LOOK_POSED[2] = m.head.zRot;
        // what the root's rotation does to the head (the stack carries it, after the stance) and the clips' neck offset, when this frame has them
        double[] rootRot = null, offset = null;
        if (firing && hasStack && rootTurns()) {
            dev.movingcastle.castlelib.rig.math.RigRootMath.fromChannels(POST_ROOT, POST_HIP[0], ROOT_M);
            rootRot = LOOK_ROOT;
            LOOK_ROOT[0] = ROOT_M.m00(); LOOK_ROOT[1] = ROOT_M.m10(); LOOK_ROOT[2] = ROOT_M.m20();
            LOOK_ROOT[3] = ROOT_M.m01(); LOOK_ROOT[4] = ROOT_M.m11(); LOOK_ROOT[5] = ROOT_M.m21();
            LOOK_ROOT[6] = ROOT_M.m02(); LOOK_ROOT[7] = ROOT_M.m12(); LOOK_ROOT[8] = ROOT_M.m22();
        }
        if (firing && postHeadAny) {
            offset = LOOK_OFFSET;
            RigWaistFollow.toMatrix(POST_HEAD[0], POST_HEAD[1], POST_HEAD[2], LOOK_OFFSET);
        }
        boolean lever = hasStack && firing && !RigLook.stanceGated(entity);
        boolean cut = RigLook.solve(FOLLOW, bent ? chainOf(b) : null, LOOK_HINGES, LOOK_BODY, LOOK_VANILLA, LOOK_POSED,
                RigLook.limits(RigJointsReloader.current()), LOOK_STANCE, LOOK_HEAD, rootRot, offset, firing ? Math.toRadians(RigLook.NECK_FOLLOW_DEG) : RigLook.limits(RigJointsReloader.current()).yLim(), lever);
        lookActive = true;
        // DECIDED(roll-look-solve-aside, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): in the roll's lead-in and recovery the solve is weighted in (1 outside a flagged clip): the stance turn, the head's
        // angles against the chest and the back's twist cut each move from what the pose had to what the solve gave, so nothing steps
        // The weight is applied ONCE: the guard's re-run (stage 3) starts from the first call's already blended yaw and hinge, so it blends against the values
        // from before the FIRST solve (kept in lookPre*), not against its own inputs (that would be 2w - w^2). The head blends against LOOK_POSED, which the
        // first call leaves as the pose's, so it is single either way.
        if (!lookPreSet) {
            lookPreSet = true;
            lookPreYaw = yaw;
            lookPreHinge2 = h[2];
        }
        double w = RollView.lookWeight();
        if (w < 1.0) {
            float fw = (float) w;
            for (int i = 0; i < 3; i++) LOOK_HEAD[i] = LOOK_POSED[i] + (LOOK_HEAD[i] - LOOK_POSED[i]) * fw;
            LOOK_HINGES[2] = lookPreHinge2 + (LOOK_HINGES[2] - lookPreHinge2) * fw;
            LOOK_STANCE[0] = lookPreYaw + (LOOK_STANCE[0] - lookPreYaw) * w;
        }
        if (cut && bent && LOOK_HINGES[2] != h[2]) rp.castlelib$setHinge(0, h[0], h[1], LOOK_HINGES[2]);
        return (float) LOOK_STANCE[0];
    }

    // ---- PROVISIONAL(head-follows-look): the head is the look plus the clips' neck offset ----

    private static final double[] LOOK_ROOT = new double[9], LOOK_OFFSET = new double[9];
    /** The clips' neck offset of the last pose pass (xRot, yRot, zRot radians), and whether one was written. */
    private static final float[] POST_HEAD = new float[3];
    private static boolean postHeadAny;
    /** PROVISIONAL(rollhead-switch): a playing clip carries the head with the body this frame (the widened face rule is not applied; the old trunk rule is). */
    private static boolean postHeadCarried;

    /** True when the root of the last pose pass turns the figure (yaw, pitch or roll not 0): the head then has the root's turn to give back. */
    private static boolean rootTurns() {
        return postRootAny && (POST_ROOT[3] != 0F || POST_ROOT[4] != 0F || POST_ROOT[5] != 0F);
    }

    // the face probe: the drawn head's world orientation against the wanted one (the look plus the offset), of the local player's last solved frame
    private static final double[] FACE_WANT = new double[9], FACE_WORLD = new double[9], FACE_ROOT = new double[9], FACE_HEAD = new double[9], FACE_TMP = new double[9];
    private static final float[] FACE_EUL = new float[3];
    private static float faceYaw;
    private static boolean faceRoot, faceValid;

    private static void captureFace(HumanoidModel<?> hm, float stanceDeg) {
        System.arraycopy(RigLook.LAST_WANT, 0, FACE_WANT, 0, 9);
        faceRoot = false;
        if (postRootAny && rootTurns()) {
            dev.movingcastle.castlelib.rig.math.RigRootMath.fromChannels(POST_ROOT, POST_HIP[0], ROOT_M);
            FACE_ROOT[0] = ROOT_M.m00(); FACE_ROOT[1] = ROOT_M.m10(); FACE_ROOT[2] = ROOT_M.m20();
            FACE_ROOT[3] = ROOT_M.m01(); FACE_ROOT[4] = ROOT_M.m11(); FACE_ROOT[5] = ROOT_M.m21();
            FACE_ROOT[6] = ROOT_M.m02(); FACE_ROOT[7] = ROOT_M.m12(); FACE_ROOT[8] = ROOT_M.m22();
            faceRoot = true;
        }
        RigWaistFollow.toMatrix(hm.head.xRot, hm.head.yRot, hm.head.zRot, FACE_HEAD);
        faceYaw = stanceDeg;
        faceValid = true;
    }

    /**
     * Harness read (probe): {@code {pitch, yaw, roll}} in degrees, the rotation from the wanted head orientation (the look plus the clips' neck offset) to the
     * head as drawn (stance, root, waist follow, head part), of the local player's last frame the head rule solved; null when there was none. 0 when the
     * face is where the rule puts it. Render thread.
     */
    public static double[] faceError() {
        if (!faceValid) return null;
        double s = Math.toRadians(faceYaw), c = Math.cos(s), sn = Math.sin(s);
        double[] ry = {c, 0, sn, 0, 1, 0, -sn, 0, c};
        double[] w = FACE_TMP;
        mat3(ry, faceRoot ? FACE_ROOT : null, w);
        mat3(w, FACE_HEAD, FACE_WORLD);
        // E = want^T world
        double[] e = new double[9];
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) e[r * 3 + k] = FACE_WANT[r] * FACE_WORLD[k] + FACE_WANT[3 + r] * FACE_WORLD[3 + k] + FACE_WANT[6 + r] * FACE_WORLD[6 + k];
        }
        RigWaistFollow.toEuler(e, 0, 0, 0, FACE_EUL);
        return new double[]{Math.toDegrees(FACE_EUL[0]), Math.toDegrees(FACE_EUL[1]), Math.toDegrees(FACE_EUL[2])};
    }

    /** out = a * b (row-major 3x3); b null = identity. */
    private static void mat3(double[] a, double[] b, double[] out) {
        if (b == null) {
            System.arraycopy(a, 0, out, 0, 9);
            return;
        }
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) out[r * 3 + k] = a[r * 3] * b[k] + a[r * 3 + 1] * b[3 + k] + a[r * 3 + 2] * b[6 + k];
        }
    }

    private static void follow(ModelPart p, float[] save, int o, float[] angles) {
        float[] v = PART;
        v[0] = save[o] = p.x;
        v[1] = save[o + 1] = p.y;
        v[2] = save[o + 2] = p.z;
        v[3] = save[o + 3] = p.xRot;
        v[4] = save[o + 4] = p.yRot;
        v[5] = save[o + 5] = p.zRot;
        if (angles != null) {
            v[3] = angles[0];
            v[4] = angles[1];
            v[5] = angles[2];
        }
        FOLLOW.apply(v);
        p.x = v[0];
        p.y = v[1];
        p.z = v[2];
        p.xRot = v[3];
        p.yRot = v[4];
        p.zRot = v[5];
    }

    private static void restore(ModelPart p, float[] save, int o) {
        p.x = save[o];
        p.y = save[o + 1];
        p.z = save[o + 2];
        p.xRot = save[o + 3];
        p.yRot = save[o + 4];
        p.zRot = save[o + 5];
    }

    /** End of a third-person entity render: puts back what {@link #followWaist} moved on this model, then {@link #endDraw()}. */
    public static void endDraw(EntityModel<?> model) {
        if (saved > 0 && SAVED_MODEL[saved - 1] == model) {
            HumanoidModel<?> m = (HumanoidModel<?>) model;
            float[] s = SAVED[--saved];
            SAVED_MODEL[saved] = null;
            restore(m.head, s, 0);
            restore(m.rightArm, s, 6);
            restore(m.leftArm, s, 12);
        }
        endDraw();
    }

    /** After {@code setupAnim} in {@code PlayerRenderer.renderHand} (first person). */
    public static void afterFirstPersonSetupAnim(PlayerModel<?> model, LivingEntity player) {
        RigMeshCache.drawing(~player.getId()); // own cache key: the first-person pose differs from the third-person one
        fpShoulder = 0;
        RigBaseState.begin(0F); // the hand pass runs setupAnim with age 0 (PlayerRenderer.renderHand)
        if (dev.movingcastle.castlelib.client.anim.AnimStateRows.ON) dev.movingcastle.castlelib.client.anim.AnimStateRows.watch(player, true, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true)); // lq-214
        boolean fire = firing, dbg = RigDebug.firstPersonActive();
        if (!fire && !dbg) return;
        int mask = 0;
        boolean posed = false;
        if (fire) {
            posed = post(model, player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true), true);
            mask = postShoulder;
        }
        if (dbg && RigDebug.onFirstPerson(model, player)) {
            posed = true;
            mask |= RigDebug.armRotMask();
        }
        if (!posed) return;
        finish(model, true);
        if (mask != 0) {
            // lq-47: keep what the sources set on the shoulder (vanilla zeroes the arm's and sleeve's xRot next)
            FP_SHOULDER[0] = model.rightArm.xRot;
            FP_SHOULDER[1] = model.rightArm.yRot;
            FP_SHOULDER[2] = model.rightArm.zRot;
            FP_SHOULDER[3] = model.leftArm.xRot;
            FP_SHOULDER[4] = model.leftArm.yRot;
            FP_SHOULDER[5] = model.leftArm.zRot;
            fpShoulder = mask;
        }
    }

    // ---- rig lq-47: first-person shoulder hook ----

    /**
     * Bits of the shoulder channels a pose source (or the first-person debug overrides) set in this hand pass: bit
     * {@code side * 3 + c}, side 0 right / 1 left, c 0 xRot / 1 yRot / 2 zRot. 0 = none: the mixin leaves vanilla alone.
     */
    private static int fpShoulder;
    private static int postShoulder;
    private static final float[] FP_SHOULDER = new float[6];

    /** The mixin's only check after vanilla zeroes the arm's / sleeve's xRot in {@code renderHand}: non-zero = re-apply. */
    public static int firstPersonShoulder() {
        return fpShoulder;
    }

    /**
     * Called by the mixin right after vanilla's {@code arm.xRot = 0} / {@code sleeve.xRot = 0} in
     * {@code PlayerRenderer.renderHand}: puts back the shoulder channels this pass's sources set on {@code part}'s side
     * (the sleeve takes the arm's values, as vanilla's setupAnim copies it). Values were clamped when set.
     */
    public static void reapplyFirstPersonShoulder(PlayerModel<?> m, ModelPart part) {
        int side;
        if (part == m.rightArm || part == m.rightSleeve) side = 0;
        else if (part == m.leftArm || part == m.leftSleeve) side = 3;
        else return;
        int bits = (fpShoulder >> side) & 7;
        if ((bits & 1) != 0) part.xRot = FP_SHOULDER[side];
        if ((bits & 2) != 0) part.yRot = FP_SHOULDER[side + 1];
        if ((bits & 4) != 0) part.zRot = FP_SHOULDER[side + 2];
    }

    // ---- harness probe (read-only; the own-arm-on-the-slice-pose hand-pass follow of combat meshes stage A is retired with the one-pass own body) ----

    /**
     * Read-only probe (harness, CASTLELIB_ARMPROBE): the face error, the root values, the hip flag, the body's hinges and the right arm part's pivot and
     * angles, as one text.
     */
    public static String probeState(PlayerModel<?> m) {
        float[] hb = ((RigPart) (Object) m.body).castlelib$hinges();
        float[] ha = ((RigPart) (Object) m.rightArm).castlelib$hinges();
        double[] fe = faceError();
        String face = fe == null ? "face_err none" : String.format(java.util.Locale.ROOT, "face_err_deg(pitch yaw roll) %.4f %.4f %.4f stance %.3f headOffset_deg(x y z) %.3f %.3f %.3f",
                fe[0], fe[1], fe[2], faceYaw, Math.toDegrees(POST_HEAD[0]), Math.toDegrees(POST_HEAD[1]), Math.toDegrees(POST_HEAD[2]));
        return face + String.format(" | root(px px px rad rad rad) %s hip %s | body xyz %.3f %.3f %.3f rot %.4f %.4f %.4f hinges %s | arm xyz %.3f %.3f %.3f rot %.4f %.4f %.4f hinges %s",
                java.util.Arrays.toString(POST_ROOT), POST_HIP[0], m.body.x, m.body.y, m.body.z, m.body.xRot, m.body.yRot, m.body.zRot,
                hb == null ? "null" : java.util.Arrays.toString(hb), m.rightArm.x, m.rightArm.y, m.rightArm.z, m.rightArm.xRot, m.rightArm.yRot, m.rightArm.zRot,
                ha == null ? "null" : java.util.Arrays.toString(ha));
    }

    /** End of the first-person hand pass ({@code renderHand} RETURN). */
    public static void endHand() {
        fpShoulder = 0;
        endDraw();
    }

    // ---- rig lq-47: hand-pass field of view ----

    /**
     * Overrides the hand-FOV policy ({@code assets/castlelib/rig/first_person.json} {@code hand_fov}) for every mod, or
     * null to fall back to the data value. {@link RigHandFov.Policy#VANILLA}: the first-person hand keeps vanilla's fixed
     * 70 degree projection; {@link RigHandFov.Policy#CAMERA}: the hand pass uses this frame's world FOV, clamped to the
     * file's [min, max], vanilla's death and fluid factors kept. An explicit override also records the hand FOV used
     * ({@link #lastHandFov()}). Any thread.
     */
    public static void setHandFovPolicy(RigHandFov.Policy policy) {
        RigHandFovEvents.override(policy);
    }

    /**
     * lq-214 P2c, PROVISIONAL(fp-body-fov): overrides the body-FOV numbers ({@code first_person.json} {@code body_fov}) for every
     * mod (the render harness and the Fable audit try numbers with it); a NaN in either clears it. Used while the hand-FOV policy
     * is {@link RigHandFov.Policy#BODY}. {@code bodyFov = clamp(option + share * (natural - option), min, max)}.
     */
    public static void setBodyFov(double natural, double share) {
        RigHandFovEvents.bodyOverride(natural, share);
    }

    /**
     * lq-379, PROVISIONAL(fp-body-fov): sets how the player's own arms are drawn on their own screen ({@code own_body_view}); the
     * option and the {@code /castlelib anim bodyview} command call it. Client thread.
     */
    public static void setOwnBodyView(dev.movingcastle.castlelib.rig.anim.AnimBodyView.OwnView view) {
        setOwnBodyView(view, true);
    }

    /** {@code push} false: the caller (the config load) applies the other options next and sends the final effective eye switch once itself (part 2b item 5). */
    public static void setOwnBodyView(dev.movingcastle.castlelib.rig.anim.AnimBodyView.OwnView view, boolean push) {
        boolean eyeWas = dev.movingcastle.castlelib.client.anim.AnimClientConfig.eyeOnNeckEffective();
        dev.movingcastle.castlelib.rig.anim.AnimBodyView.setOwnView(view);
        RigHandFovEvents.ownViewChanged();
        if (push && eyeWas != dev.movingcastle.castlelib.client.anim.AnimClientConfig.eyeOnNeckEffective()) RigEyeSwitchSync.push(); // the pick and the server follow c80
    }

    /** lq-379, c80: the casting hand's screen placement ({@code c_place}) for a cast kind id such as {@code castlelib:point}, or null. */
    public static RigHandFov.Placement castPlacement(String kind) {
        return RigHandFovEvents.castPlacement(kind);
    }

    /** The body FOV in force for the current FOV option, degrees, before vanilla's death and fluid factor (override, else the option's view, else the data). */
    public static double bodyFov() {
        return RigHandFovEvents.bodyFov();
    }

    /** The hand-FOV policy in force (the override, else the data value). */
    public static RigHandFov.Policy handFovPolicy() {
        return RigHandFovEvents.policy();
    }

    /** The hand-pass FOV (degrees) of the last frame, recorded while the policy is CAMERA or overridden; NaN before. */
    public static double lastHandFov() {
        return RigHandFovEvents.lastHandFov();
    }

    /**
     * The world-pass FOV (degrees) of the last frame as the hand-FOV listener saw it at {@code EventPriority.LOWEST} (the
     * final value after every other listener), recorded under the same conditions as {@link #lastHandFov()}; NaN before.
     */
    public static double lastWorldFov() {
        return RigHandFovEvents.lastWorldFov();
    }

    /** End of an entity render or hand pass. */
    public static void endDraw() {
        if (spineOverridden) {
            dev.movingcastle.castlelib.rig.math.RigChain.setBendXOverride(null);
            spineOverridden = false;
        }
        RigMeshCache.drawing(RigMeshCache.NO_ENTITY);
    }

    /** Bone chain part 3: fires {@link RigBonePoseEvent} for a skeleton model. One map read per draw once resolved. */
    private static void postBone(EntityModel<?> model, LivingEntity entity, float partialTick) {
        RigLayers.Resolved r = RigLayers.resolve(model);
        if (r == null) return;
        RigBonePoseEvent e = boneBusy ? new RigBonePoseEvent() : BONE_EVENT;
        boolean mine = e == BONE_EVENT;
        if (mine) boneBusy = true;
        try {
            e.reset(entity, partialTick, r.root(), r.binding());
            NeoForge.EVENT_BUS.post(e);
        } catch (RuntimeException ex) {
            LOGGER.warn("[castlelib] rig: a RigBonePoseEvent listener failed ({})", ex.toString());
        } finally {
            e.release();
            if (mine) boneBusy = false;
        }
    }

    private static boolean post(HumanoidModel<?> model, LivingEntity entity, float partialTick, boolean firstPerson) {
        RigPoseEvent e = eventBusy ? new RigPoseEvent() : EVENT;
        boolean mine = e == EVENT;
        if (mine) eventBusy = true;
        try {
            e.reset(model, entity, partialTick, firstPerson, RigJointsReloader.current());
            NeoForge.EVENT_BUS.post(e);
            if (!PoseModifiers.isEmpty()) PoseModifiers.run(model, entity, e); // rig P4b: after every source, before the clamp
            if (e.written() != 0L) RigPoseLimits.apply(e.joints(), e, e.written(), entity != null && !entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).isEmpty()); // rig P4d: rules of joints.json on what we set
            e.applyShoulderGlide(); // twist chain C: the shoulder slides with an arm a source posed (a source's own glide or elevation wins)
            e.applyRolls(); // twist chain A1: the roll channel, after the limits, before the self-collision guard and the waist follow
            return e.touched();
        } catch (RuntimeException ex) {
            LOGGER.warn("[castlelib] rig: a RigPoseEvent listener failed ({})", ex.toString());
            return e.touched();
        } finally {
            postShoulder = e.shoulderMask();
            postLegs = ((e.written() | e.baseWritten()) & LEG_BITS) != 0L; // the legs' ground test sees the base's leg writes too
            postWaistNonBase = (e.written() & WAIST_BITS) != 0L;
            postRootAny = e.copyRoot(POST_ROOT, POST_HIP);
            e.copyBaseRoot(POST_BASE_ROOT);
            postHeadAny = e.copyHeadOffset(POST_HEAD);
            postHeadCarried = e.headCarried();
            e.release();
            if (mine) eventBusy = false;
        }
    }

    /** After a pose: overlays and the hat take their base part again (angles, pivot, hinges). */
    private static void finish(HumanoidModel<?> m, boolean player) {
        m.hat.copyFrom(m.head);
        if (player) {
            PlayerModel<?> p = (PlayerModel<?>) m;
            p.leftPants.copyFrom(p.leftLeg);
            p.rightPants.copyFrom(p.rightLeg);
            p.leftSleeve.copyFrom(p.leftArm);
            p.rightSleeve.copyFrom(p.rightArm);
            p.jacket.copyFrom(p.body);
            if (RigLayers.active()) RigLayers.copyOverlayHinges(p);
        }
    }

    /** After {@code translateToHand} in {@code ItemInHandLayer.renderArmWithItem}: the item rides the hand segment. */
    public static void onArmWithItem(EntityModel<?> model, HumanoidArm arm, com.mojang.blaze3d.vertex.PoseStack pose) {
        if (!(model instanceof HumanoidModel<?> hm)) return;
        if (handFrame(hm, arm, HAND)) pose.mulPose(HAND);
    }

    /** lq-406 G1b, PROVISIONAL(c80-hand-frame): as the three-argument form, from the forearm's frame when {@code forearm} (a strapped hold). */
    public static void onArmWithItem(EntityModel<?> model, HumanoidArm arm, com.mojang.blaze3d.vertex.PoseStack pose, boolean forearm) {
        if (!forearm) {
            onArmWithItem(model, arm, pose);
            return;
        }
        if (!(model instanceof HumanoidModel<?> hm)) return;
        if (forearmFrame(hm, arm, HAND)) pose.mulPose(HAND);
    }

    /**
     * The hand segment's frame of {@code model}'s {@code arm}, relative to the frame {@code model.translateToHand(arm, ..)}
     * leaves on the pose stack (block units): multiply the pose by {@code out} after translateToHand and things drawn
     * there follow the elbow, the wrist and the forearm pronation (written at the wrist: it turns the hand piece). Returns false (and leaves {@code out} alone) when the arm is
     * straight, not a hinged cube, or Bendable Cuboids is loaded. Render thread only.
     */
    public static boolean handFrame(HumanoidModel<?> model, HumanoidArm arm, Matrix4f out) {
        return segmentFrame(model, arm, Integer.MAX_VALUE, out);
    }

    /**
     * Rig lq-47: the forearm segment's frame of {@code model}'s {@code arm} (after the elbow hinge and its bend; before the
     * wrist hinge, so it does not carry the pronation, which lives at the wrist since 0.8.11), in the same space as {@link #handFrame}: relative to the frame
     * {@code model.translateToHand(arm, ..)} leaves on the pose stack, block units, slim shift handled alike. So
     * {@code handFrame} = {@code forearmFrame} x the wrist segment's transform. Returns false (and leaves {@code out}
     * alone) when the elbow hinge is straight (the forearm frame is then the arm part's frame), the arm is not a hinged
     * cube, or Bendable Cuboids is loaded. Render thread only.
     */
    public static boolean forearmFrame(HumanoidModel<?> model, HumanoidArm arm, Matrix4f out) {
        return segmentFrame(model, arm, 1, out);
    }

    private static boolean segmentFrame(HumanoidModel<?> model, HumanoidArm arm, int segment, Matrix4f out) {
        if (!RigLayers.active()) return false;
        ModelPart part = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        float[] h = ((RigPart) (Object) part).castlelib$hinges();
        if (h == null) return false;
        RigChain chain = chainOf(part);
        if (chain == null) return false;
        float shift = 0F;
        if (model instanceof PlayerModel<?> && ((RigPlayerModel) model).castlelib$slim()) {
            shift = arm == HumanoidArm.RIGHT ? 0.5F : -0.5F; // as PlayerModel.translateToHand
        }
        return FRAME.composeSegment(chain, h, segment, shift, part.xRot, part.yRot, part.zRot, out);
    }

    private static RigChain chainOf(ModelPart part) {
        for (ModelPart.Cube c : ((ModelPartAccessor) (Object) part).castlelib$cubes()) {
            if (c instanceof RigCube rc) return rc.chain();
        }
        return null;
    }
}
