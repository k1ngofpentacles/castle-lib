package dev.movingcastle.castlelib.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.rig.math.RigObbFit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Rig lq-49: the held item's extent as a box in the frame {@code translateToHand} (plus the hand frame) leaves on the pose
 * stack, measured once per baked model and hand, cached by the {@link BakedModel} (cleared on every resource reload).
 *
 * <p>The transform is ItemInHandLayer.renderArmWithItem's and ItemRenderer.render's, in their order (neoforge-21.1.265
 * sources): {@code mulPose(XP -90)}, {@code mulPose(YP 180)}, {@code translate(+-1/16, 0.125, -0.625)}
 * (ItemInHandLayer.java:67-70), then {@code ClientHooks.handleCameraTransforms} = {@code model.applyTransform(ctx, pose,
 * left)} (the model's {@code thirdperson_*hand} display transform; ItemRenderer.java:123), then
 * {@code translate(-0.5, -0.5, -0.5)} (ItemRenderer.java:124). The geometry is the returned model's quads over its
 * render passes (ItemRenderer.java:125-134, renderModelLists :89-100; quads with see-through texels left out when any
 * opaque quad remains), or, for a custom renderer (and the trident in hand, ItemRenderer.java:125), the vertices its
 * {@code BlockEntityWithoutLevelRenderer} emits into a recording buffer once (ItemRenderer.java:156, on the stack after
 * the -0.5 translate). Fix tight boxes: that geometry is fitted with up to four oriented boxes ({@link RigObbFit}).
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RigItemExtent {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    /** A bound on distinct baked models kept (dynamic models may make new instances); past it the map starts over. */
    private static final int MAX_MODELS = 512;
    private static final float[] NONE = new float[0];
    private static final Map<BakedModel, float[][]> CACHE = new IdentityHashMap<>();
    private static final Direction[] DIRS = Direction.values();

    private RigItemExtent() {
    }

    @SubscribeEvent
    public static void onRegister(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> clear());
    }

    public static void clear() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    /** The baked model ItemInHandRenderer.renderItem draws for {@code stack} in {@code entity}'s hand (seed as there). */
    public static BakedModel modelFor(LivingEntity entity, ItemStack stack, HumanoidArm arm) {
        ItemDisplayContext ctx = arm == HumanoidArm.LEFT ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        return Minecraft.getInstance().getItemRenderer().getModel(stack, entity.level(), entity,
                entity.getId() + ctx.ordinal());
    }

    /**
     * The item's boxes ({@code 12 * k} floats, k in 1..4, RigObb layout, block units) in the hand frame, or null when
     * nothing is drawn. Render thread.
     */
    public static float[] boxFor(BakedModel model, ItemStack stack, HumanoidArm arm) {
        float[][] e;
        synchronized (CACHE) {
            e = CACHE.get(model);
        }
        int slot = arm == HumanoidArm.LEFT ? 1 : 0;
        if (e != null && e[slot] != null) return e[slot] == NONE ? null : e[slot];
        float[] box;
        try {
            box = measure(model, stack, arm == HumanoidArm.LEFT);
        } catch (RuntimeException ex) {
            LOGGER.warn("[castlelib] rig: could not measure the held item {} ({}); no item collision for it",
                    stack.getItem(), ex.toString());
            box = null;
        }
        synchronized (CACHE) {
            if (CACHE.size() >= MAX_MODELS) CACHE.clear();
            e = CACHE.computeIfAbsent(model, k -> new float[2][]);
            e[slot] = box == null ? NONE : box;
        }
        return box;
    }

    private static float[] measure(BakedModel model, ItemStack stack, boolean left) {
        ItemDisplayContext ctx = left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
        PoseStack pose = new PoseStack();
        // ItemInHandLayer.renderArmWithItem :67-70, then the hold (rig/joints.json) the way ItemInHandLayerRigMixin multiplies it, before the display
        // transform; without the hold the guard tested the item as vanilla holds it (pointing forward) while the mesh was drawn standing up along the forearm
        pose.mulPose(RigHolds.itemFrame(left, RigHoldTable.holdFor(stack)));
        // ItemRenderer.render :123-124
        BakedModel drawn = ClientHooks.handleCameraTransforms(pose, model, ctx, left);
        pose.translate(-0.5F, -0.5F, -0.5F);
        Matrix4f m = new Matrix4f(pose.last().pose());
        Points pts = new Points();
        if (!drawn.isCustomRenderer() && !stack.is(Items.TRIDENT)) {
            // opaque quads first; a quad with see-through texels (item/generated's full-square front and back faces,
            // ItemModelGenerator.processFrames :48-53) is left out, its outline is in the side quads (:58-145)
            Points all = new Points();
            RandomSource random = RandomSource.create();
            for (BakedModel pass : drawn.getRenderPasses(stack, true)) {
                for (Direction d : DIRS) {
                    random.setSeed(42L);
                    quads(pass.getQuads(null, d, random), m, pts, all);
                }
                random.setSeed(42L);
                quads(pass.getQuads(null, null, random), m, pts, all);
            }
            if (pts.count == 0) pts = all;
        } else {
            // the custom renderer draws on the stack after the -0.5 translate (ItemRenderer.java:124 then :156), so its
            // vertices, recorded from identity, take m as they are
            Recorder rec = new Recorder(m);
            IClientItemExtensions.of(stack).getCustomRenderer().renderByItem(stack, ctx, new PoseStack(), rec,
                    0xF000F0, OverlayTexture.NO_OVERLAY);
            pts = rec.points;
        }
        if (pts.count == 0) return null;
        return RigObbFit.fit(pts.xyz, pts.count, 4, RigObbFit.MAX_SEGMENTS);
    }

    /** Adds each quad's four corners (through {@code m}) to {@code all}, and to {@code opaque} when no texel is clear. */
    private static void quads(java.util.List<BakedQuad> list, Matrix4f m, Points opaque, Points all) {
        Vector3f p = new Vector3f();
        for (BakedQuad q : list) {
            int[] v = q.getVertices();
            int stride = v.length / 4; // four vertices per quad (BakedQuad), BLOCK format (IQuadTransformer.STRIDE)
            if (stride < IQuadTransformer.UV0 + 2) continue;
            boolean solid = opaque(q, v, stride);
            for (int i = 0; i < 4; i++) {
                int o = i * stride + IQuadTransformer.POSITION;
                m.transformPosition(Float.intBitsToFloat(v[o]), Float.intBitsToFloat(v[o + 1]),
                        Float.intBitsToFloat(v[o + 2]), p);
                all.add(p.x, p.y, p.z);
                if (solid) opaque.add(p.x, p.y, p.z);
            }
        }
    }

    /** True when no texel inside the quad's UV rectangle is fully transparent (SpriteContents.isTransparent, frame 0). */
    private static boolean opaque(BakedQuad q, int[] v, int stride) {
        TextureAtlasSprite sprite = q.getSprite();
        if (sprite == null) return true;
        float u0 = Float.POSITIVE_INFINITY, v0 = Float.POSITIVE_INFINITY;
        float u1 = Float.NEGATIVE_INFINITY, v1 = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 4; i++) {
            int o = i * stride + IQuadTransformer.UV0;
            float u = sprite.getUOffset(Float.intBitsToFloat(v[o]));
            float w = sprite.getVOffset(Float.intBitsToFloat(v[o + 1]));
            u0 = Math.min(u0, u);
            u1 = Math.max(u1, u);
            v0 = Math.min(v0, w);
            v1 = Math.max(v1, w);
        }
        SpriteContents c = sprite.contents();
        int width = c.width(), height = c.height();
        int x0 = clamp((int) Math.floor(u0 * width + 1.0E-3F), width), x1 = clamp((int) Math.ceil(u1 * width - 1.0E-3F) - 1, width);
        int y0 = clamp((int) Math.floor(v0 * height + 1.0E-3F), height), y1 = clamp((int) Math.ceil(v1 * height - 1.0E-3F) - 1, height);
        for (int y = y0; y <= Math.max(y0, y1); y++) {
            for (int x = x0; x <= Math.max(x0, x1); x++) {
                if (c.isTransparent(0, x, y)) return false;
            }
        }
        return true;
    }

    private static int clamp(int i, int size) {
        return Math.max(0, Math.min(size - 1, i));
    }

    /** A growable xyz list. */
    private static final class Points {
        float[] xyz = new float[96];
        int count;

        void add(float x, float y, float z) {
            if (3 * count + 3 > xyz.length) xyz = java.util.Arrays.copyOf(xyz, xyz.length * 2);
            xyz[3 * count] = x;
            xyz[3 * count + 1] = y;
            xyz[3 * count + 2] = z;
            count++;
        }
    }
    /**
     * A buffer source whose every buffer records the vertices it receives (already posed by the renderer's own stack),
     * through {@code m}; entity render types draw quads, so consecutive groups of four are the polygons.
     */
    private static final class Recorder implements MultiBufferSource, VertexConsumer {
        final Points points = new Points();
        private final Matrix4f m;
        private final Vector3f p = new Vector3f();

        Recorder(Matrix4f m) {
            this.m = m;
        }

        @Override
        public VertexConsumer getBuffer(net.minecraft.client.renderer.RenderType type) {
            return this;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            m.transformPosition(x, y, z, p);
            points.add(p.x, p.y, p.z);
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
    }
}
