package dev.movingcastle.castlelib.client.combat;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.ItemAbilities;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.function.Function;

/**
 * lq-378b: the perfect block's flash in the blocker's own view. The own shield is drawn in the hand pass, over the world, so a world
 * particle at its face is hidden; this draws the same flash in the shield item's own frame, right after the shield, in the hand pass's
 * buffer source. Same frames, alpha, life and roll as {@link WardFlashParticle} ({@link WardFlashMath}); the size is the world quad's
 * half-extent in blocks converted to the item frame by the frame's own scale ({@link WardFlashMath#toItemSpace}), so it keeps the
 * third-person proportion to the plate. Depth-tested against the hand pass (the plate hides what is behind it, the ring shows past the
 * rim), no depth write. lq-378c: it sits on the plate face the camera sees (vanilla's blocking display turns the shield about y, so
 * that is the inner face in the own view), offset toward the camera; the plate stays under it and a hand or sword in front covers it.
 * It ends only when its life is up; while the hand pass does not draw it nothing is drawn and the rest plays if the view returns. The white contact spark is the host's {@code shield_spark} sheet drawn additively the same way. Client only;
 * compile-only in the pack test (not verified in game). Idle: one boolean read per drawn held item.
 */
public final class OwnWardFlash {
    public static final ResourceLocation SPARK_TEXTURE = ResourceLocation.fromNamespaceAndPath("thaumaturge", "textures/particle/shield_spark.png");
    private static final int EMISSIVE_LIGHT = 0xF000F0;

    private static final OwnFlashState STATE = new OwnFlashState();
    private static final Vector3f SCALE = new Vector3f();
    private static final Vector3f FACE_FRONT = new Vector3f(), FACE_BACK = new Vector3f();

    /** The eyes shader (texture x vertex colour, no lighting), translucent or additive, depth tested, no depth write, no cull. */
    private static final Function<ResourceLocation, RenderType> TRANSLUCENT = Util.memoize(tex -> RenderType.create("castlelib_own_ward_flash",
            DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, true, RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_EYES_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(tex, false, false))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false)));
    private static final Function<ResourceLocation, RenderType> ADDITIVE = Util.memoize(tex -> RenderType.create("castlelib_own_spark",
            DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, true, RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_EYES_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(tex, false, false))
                    .setTransparencyState(RenderStateShard.ADDITIVE_TRANSPARENCY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false)));

    private OwnWardFlash() {
    }

    /** Starts the own-view flash (values drawn once, as the particle draws them). */
    public static void start(long now, RandomSource random) {
        int life = WardFlashMath.BASE_LIFE + random.nextInt(WardFlashMath.LIFE_JITTER);
        float size = WardFlashMath.halfExtent(random.nextGaussian());
        float roll = (float) Math.toRadians(random.nextInt(360));
        STATE.start(now, life, roll, size);
    }

    public static boolean live() {
        return STATE.live();
    }

    /**
     * Called from the hand pass right after the held item is drawn, only when {@link #live()}. Draws when the item is the blocking
     * shield of this hand. {@code pose} is the hand frame (the item's display transform is applied here, as {@code ItemRenderer} does).
     */
    public static void draw(LocalPlayer player, InteractionHand hand, ItemStack stack, PoseStack pose, MultiBufferSource buffers) {
        if (!player.isBlocking() || player.getUsedItemHand() != hand || !stack.canPerformAction(ItemAbilities.SHIELD_BLOCK)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        int age = STATE.ageAt(mc.level.getGameTime());
        if (age < 0) return;
        boolean left = (hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite()) == HumanoidArm.LEFT;
        BakedModel model = mc.getItemRenderer().getModel(stack, player.level(), player, 0);
        pose.pushPose();
        try {
            model.applyTransform(left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, pose, left);
            pose.last().pose().getScale(SCALE);
            float scale = (SCALE.x + SCALE.y + SCALE.z) / 3F;
            // the shield (and anything else in the buffer source) first, so our quads are depth tested against the plate
            if (buffers instanceof MultiBufferSource.BufferSource source) source.endBatch();
            // the plate face the camera sees (the hand pass's camera is the view origin): vanilla's blocking display turns the shield
            // about y, so the outer face can point away; the bias then runs along the item's z toward the camera
            Matrix4f m = pose.last().pose();
            m.transformPosition(WardFlashMath.ITEM_ORIGIN, WardFlashMath.ITEM_ORIGIN, WardFlashMath.ITEM_ORIGIN + WardFlashMath.PLATE_FRONT_Z, FACE_FRONT);
            m.transformPosition(WardFlashMath.ITEM_ORIGIN, WardFlashMath.ITEM_ORIGIN, WardFlashMath.ITEM_ORIGIN + WardFlashMath.PLATE_BACK_Z, FACE_BACK);
            float sign = WardFlashMath.cameraFacingSign(FACE_FRONT.lengthSquared(), FACE_BACK.lengthSquared());
            float cz = WardFlashMath.faceZ(sign);
            float sparkAlpha = WardFlashMath.sparkAlpha(age);
            if (sparkAlpha > 0F) {
                RenderType type = ADDITIVE.apply(SPARK_TEXTURE);
                float h = WardFlashMath.toItemSpace(WardFlashMath.sparkAcross(WardFlashMath.SPARK_SCALE) / 2F, scale);
                float off = WardFlashMath.toItemSpace(WardFlashMath.OFF_FACE / 2F, scale); // a half bias, under the flash, off the coplanar plate
                int f = WardFlashMath.sparkFrame(age);
                quad(buffers.getBuffer(type), pose, cz + sign * off, h, 0F, f, WardFlashMath.SPARK_FRAMES, sparkAlpha);
                if (buffers instanceof MultiBufferSource.BufferSource source) source.endBatch(type);
            }
            float alpha = WardFlashMath.alpha(age, STATE.life());
            if (alpha > 0F) {
                float h = WardFlashMath.toItemSpace(STATE.halfExtentBlocks(), scale);
                float off = WardFlashMath.toItemSpace(WardFlashMath.OFF_FACE, scale);
                int f = WardFlashMath.frameIndex((float) age / (float) STATE.life());
                quad(buffers.getBuffer(TRANSLUCENT.apply(WardFlashParticle.TEXTURE)), pose, cz + sign * off, h, STATE.roll(), f, WardFlashMath.FRAMES, alpha);
            }
        } finally {
            pose.popPose();
        }
    }

    /** One quad in the item's xy plane at depth {@code z}, half-extent {@code h}, rolled; the corner to UV map of {@code SingleQuadParticle}. */
    private static void quad(VertexConsumer b, PoseStack pose, float z, float h, float roll, int frame, int frames, float alpha) {
        float u0 = (float) frame / frames, u1 = (float) (frame + 1) / frames;
        float c = (float) Math.cos(roll), s = (float) Math.sin(roll);
        float cx = WardFlashMath.ITEM_ORIGIN, cy = WardFlashMath.ITEM_ORIGIN;
        float[][] corners = {{-h, -h, u1, 1F}, {-h, h, u1, 0F}, {h, h, u0, 0F}, {h, -h, u0, 1F}};
        for (float[] k : corners) {
            float x = k[0] * c - k[1] * s, y = k[0] * s + k[1] * c;
            b.addVertex(pose.last(), cx + x, cy + y, z).setColor(1F, 1F, 1F, alpha).setUv(k[2], k[3])
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(EMISSIVE_LIGHT).setNormal(pose.last(), 0F, 0F, 1F);
        }
    }
}
