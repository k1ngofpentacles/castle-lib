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
    public static void afterSetupAnim(EntityModel<?> model, LivingEntity entity, float partialTick) {
        RigMeshCache.drawing(entity.getId());
        boolean fire = firing, dbg = RigDebug.isActive();
        if (!fire && !dbg) return;
        if (!(model instanceof HumanoidModel<?> hm)) return;
        boolean player = hm instanceof PlayerModel<?>;
        boolean posed = fire && post(hm, entity, partialTick, false);
        if (dbg) posed |= RigDebug.onRender(hm, entity, player, player && ((RigPlayerModel) hm).castlelib$slim());
        if (posed) {
            followWaist(hm);
            finish(hm, player);
        }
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
        float[] h = ((RigPart) (Object) m.body).castlelib$hinges();
        if (h == null || (h[0] == 0F && h[1] == 0F && h[2] == 0F) || !RigLayers.active()) return;
        if (saved >= MAX_SAVED) return; // nested renders deeper than any vanilla path: draw unfollowed
        ModelPart b = m.body;
        if (!FOLLOW.frame(chainOf(b), h, b.x, b.y, b.z, b.xRot, b.yRot, b.zRot)) return;
        float[] s = SAVED[saved];
        SAVED_MODEL[saved++] = m;
        follow(m.head, s, 0);
        follow(m.rightArm, s, 6);
        follow(m.leftArm, s, 12);
    }

    private static void follow(ModelPart p, float[] save, int o) {
        float[] v = PART;
        v[0] = save[o] = p.x;
        v[1] = save[o + 1] = p.y;
        v[2] = save[o + 2] = p.z;
        v[3] = save[o + 3] = p.xRot;
        v[4] = save[o + 4] = p.yRot;
        v[5] = save[o + 5] = p.zRot;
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
        boolean fire = firing, dbg = RigDebug.firstPersonActive();
        if (!fire && !dbg) return;
        boolean posed = fire && post(model, player,
                Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true), true);
        if (dbg) posed |= RigDebug.onFirstPerson(model, player);
        if (posed) finish(model, true);
    }

    /** End of an entity render or hand pass. */
    public static void endDraw() {
        RigMeshCache.drawing(RigMeshCache.NO_ENTITY);
    }

    private static boolean post(HumanoidModel<?> model, LivingEntity entity, float partialTick, boolean firstPerson) {
        RigPoseEvent e = eventBusy ? new RigPoseEvent() : EVENT;
        boolean mine = e == EVENT;
        if (mine) eventBusy = true;
        try {
            e.reset(model, entity, partialTick, firstPerson, RigJointsReloader.current());
            NeoForge.EVENT_BUS.post(e);
            return e.touched();
        } catch (RuntimeException ex) {
            LOGGER.warn("[castlelib] rig: a RigPoseEvent listener failed ({})", ex.toString());
            return e.touched();
        } finally {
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

    /**
     * The hand segment's frame of {@code model}'s {@code arm}, relative to the frame {@code model.translateToHand(arm, ..)}
     * leaves on the pose stack (block units): multiply the pose by {@code out} after translateToHand and things drawn
     * there follow the elbow, forearm twist and wrist. Returns false (and leaves {@code out} alone) when the arm is
     * straight, not a hinged cube, or Bendable Cuboids is loaded. Render thread only.
     */
    public static boolean handFrame(HumanoidModel<?> model, HumanoidArm arm, Matrix4f out) {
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
        return FRAME.compose(chain, h, shift, part.xRot, part.yRot, part.zRot, out);
    }

    private static RigChain chainOf(ModelPart part) {
        for (ModelPart.Cube c : ((ModelPartAccessor) (Object) part).castlelib$cubes()) {
            if (c instanceof RigCube rc) return rc.chain();
        }
        return null;
    }
}
