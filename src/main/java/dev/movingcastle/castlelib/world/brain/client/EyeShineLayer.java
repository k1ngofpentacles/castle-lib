package dev.movingcastle.castlelib.world.brain.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Fox;

/**
 * lq-333 p2d: the glint of a scavenger's eyes in the dark. It draws the parent model once more with a texture that holds only the
 * eye pixels, through {@link RenderType#eyes} (full bright, like the spider's eyes). It returns at once while
 * {@link EyeShineClient} holds no id, so an idle world costs one map-empty check per wolf or fox drawn. Draws only for an entity
 * the server listed, whose shine has not run out, and only when the light at its eyes is no more than the limit the server sent
 * (PROVISIONAL(wb-t9)); a sleeping fox draws nothing (its eyes are shut).
 */
public final class EyeShineLayer<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T, M> {
    private final ResourceLocation texture;

    public EyeShineLayer(RenderLayerParent<T, M> parent, ResourceLocation texture) {
        super(parent);
        this.texture = texture;
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int packedLight, T entity, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (EyeShineClient.size() == 0 || entity.isInvisible() || !entity.isAlive()) {
            return;
        }
        if (!EyeShineClient.shining(entity.getId(), entity.level().getGameTime())) {
            return;
        }
        if (entity instanceof Fox fox && fox.isSleeping()) {
            return;
        }
        if (entity.level().getMaxLocalRawBrightness(BlockPos.containing(entity.getEyePosition())) > EyeShineClient.maxLight()) {
            return;
        }
        getParentModel().renderToBuffer(pose, buffers.getBuffer(RenderType.eyes(texture)), LightTexture.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY, -1);
    }
}
