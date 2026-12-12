package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.movingcastle.castlelib.client.anim.AnimClientConfig;
import dev.movingcastle.castlelib.rig.anim.AnimBodyView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;

/**
 * One-pass own body (brief castle-lib-one-pass part 1, PROVISIONAL(one-pass-own-body); user card 2026-12-11 "The world pass (Recommended)"): with
 * {@code own_body_view = c80}, first person and {@code own_body} on, the local player's posed model is drawn ONCE, in the WORLD pass, through the entity
 * dispatcher like any other entity ({@code LevelRendererOwnBodyMixin} lifts vanilla's camera-entity skip), at the world's own projection, fog, light,
 * depth and Iris passes. The hand pass draws no own arm and no held item then ({@code ItemInHandRendererHandMixin}).
 *
 * <p>While it draws, {@link #drawing()} is true: the head and hat parts and every layer but the item in hand are hidden (a helmet would hang around the
 * camera; PlayerRendererRigMixin / LivingEntityRendererRigMixin read it), the torso keeps its front faces only ({@link OwnBodyMath#facesFor}), and the
 * head yaw is the live view yaw ({@link #headYaw}), not the per-tick lerp, so the arms and the face eye do not lag a fast turn.
 *
 * <p>Before the camera: {@link #prePose} poses the same model once at the start of the frame ({@code Camera.setup} head) into a no-op buffer, with every
 * part hidden, so the camera takes THIS frame's head ({@link RigHeadEyeRecord}); the world draw poses it again (the pose reads are idempotent for one
 * frame and one partial tick: see the notes of the brief). Client thread only.
 */
public final class OwnBodyDraw {
    /** True while the model is posed for the camera or drawn in the world pass (the mixins read it). */
    private static boolean drawing;
    /** True while the draw is only the pose for the camera: every part and layer hidden, nothing reaches a buffer. */
    private static boolean poseOnly;
    /** True while the dispatcher draws the player in the world pass. */
    private static boolean world;
    private static final PoseStack PRE = new PoseStack();

    private OwnBodyDraw() {
    }

    /** True while the model is being posed for the camera or drawn in the world pass (the renderer's parts and layers are being filtered). */
    public static boolean drawing() {
        return drawing;
    }

    /** True while the model is only posed for the camera (nothing is drawn: parts, layers and held items all hidden). */
    public static boolean poseOnly() {
        return poseOnly;
    }

    /** True while the dispatcher draws the own body in the world pass. */
    public static boolean worldDrawing() {
        return world;
    }

    /**
     * Part 3 item 2: true when the dispatcher's fire billboard is not to be drawn for {@code entity}: the own body while it is drawn in the world pass
     * (vanilla's screen overlay shows the burning). Part 3 item 3: nothing here touches the blob shadow, which is drawn for the own body as for any entity
     * (USER card 2026-12-11, "Show it (Recommended)").
     */
    public static boolean skipFlame(Entity entity) {
        return world && entity == Minecraft.getInstance().player;
    }

    /** Hides what the first-person body must not show: head and hat (and, for the camera's pose, everything). Called from {@code PlayerRenderer.setModelProperties}. */
    public static void hideParts(PlayerModel<AbstractClientPlayer> m) {
        m.head.visible = false;
        m.hat.visible = false;
        if (poseOnly) { // the body is posed for the camera's sake, nothing is drawn
            m.body.visible = false;
            m.jacket.visible = false;
            m.rightLeg.visible = false;
            m.leftLeg.visible = false;
            m.rightPants.visible = false;
            m.leftPants.visible = false;
            m.rightArm.visible = false;
            m.rightSleeve.visible = false;
            m.leftArm.visible = false;
            m.leftSleeve.visible = false;
        } else {
            OwnBodyHands.hideArms(m); // part 2: the arm of a hand the hand pass keeps (map, food, spyglass, a mod's takeover) is not drawn twice
        }
    }

    /**
     * The conditions of the own-body draw: the switch, the c80 view, first person, the player the camera is on, not F1 ({@code hideGui}: vanilla's hand pass
     * draws no hand then either), not dead, invisible, spectating, sleeping, gliding, swimming or spinning, standing or crouching.
     */
    public static boolean wanted(AbstractClientPlayer player) {
        if (!AnimClientConfig.ownBody() || AnimBodyView.ownView() != AnimBodyView.OwnView.C80) return false;
        Minecraft mc = Minecraft.getInstance();
        if (player != mc.player || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson() || mc.options.hideGui) return false;
        if (player.isDeadOrDying() || player.isInvisible() || player.isSpectator() || player.isSleeping() || player.isFallFlying() || player.isVisuallySwimming() || player.isAutoSpinAttack()) return false;
        Pose pose = player.getPose();
        return pose == Pose.STANDING || pose == Pose.CROUCHING;
    }

    /** {@link #wanted} for the local player (the level renderer's lift and the hand pass ask this). */
    public static boolean wantedNow() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && wanted(p);
    }

    /**
     * THE one gate, computed once per frame at the head of {@code Camera.setup} ({@link #beginFrame}, {@link #prePose}): true when the own body is wanted
     * AND this frame's pose for the camera reached the model's {@code setupAnim} (so no {@code RenderPlayerEvent.Pre} / {@code RenderLivingEvent.Pre}
     * handler cancelled or replaced the render, as Witchery's transformation does). The world-pass lift asks it; the hand pass asks {@link #worldDrew}.
     */
    private static boolean bodyFrame;
    /** True once the world draw of this frame reached {@code setupAnim}: the hand pass is cancelled only then (the player is never left with no arm). */
    private static boolean worldDrew;

    /** The frame's start ({@code Camera.setup} head): the gate is closed until {@link #prePose} opens it. */
    public static void beginFrame() {
        bodyFrame = false;
        worldDrew = false;
        worldDraws = 0;
    }

    /** Part 3 item 4: how many times the own body was drawn in this frame's main world pass (it is once; asked by the tests and the probe). */
    private static int worldDraws;

    public static int worldDraws() {
        return worldDraws;
    }

    /**
     * Part 3 item 4 (the Iris double draw): true when {@code entity} is the local player and the body was already drawn in this frame's world pass, so the
     * wrapper skips the repeat altogether (a plain second draw would put the head and helmet round the camera). Nothing in vanilla's entity loop or Iris's
     * entity pass does this today (Iris's hand pass ran twice, which is gone with the hand-pass body); this is the guard that keeps "once per frame" true.
     */
    public static boolean repeatDraw(Entity entity) {
        return worldDraws > 0 && bodyFrame && entity == Minecraft.getInstance().player;
    }

    /** The level renderer's lift: the gate of this frame. */
    public static boolean bodyFrame() {
        return bodyFrame;
    }

    /** The hand pass's gate: true only when the body was really drawn in this frame's world pass. */
    public static boolean worldDrew() {
        return worldDrew;
    }

    /** From {@link RigHeadEyeRecord#capture}: the world draw posed the model, so it is on the screen. */
    static void markDrew() {
        worldDrew = true;
    }

    /** The level renderer's inject at the head of {@code renderEntity}: true (and the flags up) when {@code entity} is the local player and the gate is open; pair with {@link #endWorld}. */
    public static boolean beginWorld(Entity entity) {
        if (!bodyFrame || entity != Minecraft.getInstance().player) return false;
        drawing = true;
        world = true;
        worldDraws++;
        RigHeadEyeRecord.beginWorld();
        return true;
    }

    public static void endWorld() {
        if (!world) return;
        drawing = false;
        world = false;
        RigHeadEyeRecord.end();
    }

    /**
     * Which layers the own body draws: everything as for another player except what hangs at the head (it would fill the camera): the head-item layer, the
     * helmet (filtered by slot in {@code HumanoidArmorLayerOwnBodyMixin}) and a Curios layer while a head or hat curio is worn. The pose for the camera
     * draws no layer. Called per layer only while {@link #drawing()}.
     */
    public static boolean layerShown(net.minecraft.client.renderer.entity.layers.RenderLayer<?, ?> layer, LivingEntity entity) {
        if (poseOnly) return false;
        // an ALLOW-list (a deny-list leaks every layer that follows the head: stuck arrows and stingers, Witchery's demon head, any mod's hat):
        // the armour layer (its head slot is skipped in HumanoidArmorLayerOwnBodyMixin), the elytra, the cape, the item in hand, the parrot on the
        // shoulder, and the pack's known body layers (DECIDED(own-body-layers), USER 2026-12-11: OwnBodyLayers; Curios' layer only for the torso and arm
        // slots, CuriosLayerOwnBodyMixin). Everything else is hidden: a head-following layer never goes on the list.
        return OwnBodyLayers.isBodyLayer(layer.getClass()) || layer instanceof OwnBodyLayers.CuriosSlotFilter
                || layer instanceof net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer<?, ?, ?>
                || layer instanceof net.minecraft.client.renderer.entity.layers.ElytraLayer<?, ?>
                || layer instanceof net.minecraft.client.renderer.entity.layers.CapeLayer
                || layer instanceof net.minecraft.client.renderer.entity.layers.ItemInHandLayer<?, ?>
                || layer instanceof net.minecraft.client.renderer.entity.layers.ParrotOnShoulderLayer<?>;
    }

    /**
     * The head yaw the renderer uses for the own body: the live view yaw ({@code getViewYRot}, the mouse's), not the per-tick {@code yHeadRot} lerp, so the
     * head, the arms and the face eye follow a fast turn this frame. {@code vanilla} for every other entity and every other draw.
     */
    public static float headYaw(LivingEntity entity, float partial, float vanilla) {
        if (!drawing || entity != Minecraft.getInstance().player) return vanilla;
        return entity.getViewYRot(partial);
    }

    /**
     * The pose for the camera: poses the local player's model for this frame before {@code Camera.setup} moves the camera, into a no-op buffer, so the
     * camera takes this frame's head. Returns at once unless the body is wanted. Side effects of the pose hooks run again in the world draw; they are
     * idempotent for one frame and one partial tick ({@code SneakWalk.watch}: a zero step; {@code AnimStateRows.watch}: keyed by game time and view;
     * {@code RigLookLean.apply}: a set add; the clip engines sample by time).
     */
    public static void prePose(LocalPlayer player, float partial) {
        bodyFrame = false;
        if (!wanted(player)) return;
        OwnBodyHands.compute(player); // part 2: which hands the hand pass keeps, decided once for the world draw and the hand pass of this frame
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        // The renderer's tail (the name tag path) reads the dispatcher's camera and level, which LevelRenderer.renderLevel sets only after this frame's
        // Camera.setup, and which are null on the first frame after launch and after every rejoin (EntityRenderDispatcher.setLevel(null)): set them as
        // renderLevel will (the same camera object, its position of the last frame; the camera entity's name tag is not drawn anyway)
        net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        if (dispatcher.camera == null && mc.level != null) dispatcher.prepare(mc.level, mc.gameRenderer.getMainCamera(), mc.crosshairPickEntity);
        Vec3 off = renderer.getRenderOffset(player, partial); // the dispatcher adds the renderer's own offset (a crouching player is drawn 2/16 lower)
        RigHeadEyeRecord.beginPre(off);
        drawing = true;
        poseOnly = true;
        try {
            renderer.render(player, player.getViewYRot(partial), partial, PRE, NoBuffers.INSTANCE, 0);
        } finally {
            drawing = false;
            poseOnly = false;
            RigHeadEyeRecord.end();
        }
        // a Pre-event handler that cancelled or replaced the render (Witchery's stand-in, a rolling armour) never reached setupAnim: no record, gate shut
        bodyFrame = RigHeadEyeRecord.fresh(player);
    }

    /** A buffer source that takes nothing: the pose-only draw has every part and layer hidden, but the renderer still asks for its buffer once. */
    private static final class NoBuffers implements MultiBufferSource {
        static final NoBuffers INSTANCE = new NoBuffers();
        private static final VertexConsumer NONE = new VertexConsumer() {
            @Override
            public VertexConsumer addVertex(float x, float y, float z) {
                return this;
            }

            @Override
            public VertexConsumer setColor(int r, int g, int b, int a) {
                return this;
            }

            @Override
            public VertexConsumer setUv(float u, float v) {
                return this;
            }

            @Override
            public VertexConsumer setUv1(int u, int v) {
                return this;
            }

            @Override
            public VertexConsumer setUv2(int u, int v) {
                return this;
            }

            @Override
            public VertexConsumer setNormal(float x, float y, float z) {
                return this;
            }
        };

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return NONE;
        }
    }
}
