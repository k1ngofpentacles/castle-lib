package dev.movingcastle.castlelib.mixin.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.rig.OwnBodyDraw;
import dev.movingcastle.castlelib.client.rig.OwnBodyLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;

/**
 * DECIDED(own-body-layers), USER 2026-12-11 ("Allowed list, plus the pack's known body layers"): Curios' layer is drawn on the own body, but only for the
 * slots whose renderers draw on the torso or the arms ({@link OwnBodyLayers#CURIOS_SLOTS}); the head, hat, face, charm and curio slots are skipped (the
 * generic slots' renderers place themselves anywhere, the head among them). Cosmetic stacks use the slot of the item they replace, so they go through the
 * same test. Soft: named by string, {@link Pseudo}, {@code require = 0}. Signature read from Curios 9.6.1 ({@code CuriosLayer.render} runs one lambda per slot
 * type, {@code lambda$render$1(LivingEntity, PoseStack, MultiBufferSource, int, float x6, String slot, ICurioStacksHandler)}); a Curios version that renames
 * the lambda finds no target and the layer stays hidden on the own body (the allow-list admits it only through the marker interface this mixin adds, so a
 * mixin that did not apply cannot let a head slot through). Idle cost: one static boolean read per slot type, only while the own body is drawn.
 */
@Pseudo
@Mixin(targets = "top.theillusivec4.curios.client.render.CuriosLayer", remap = false)
public abstract class CuriosLayerOwnBodyMixin implements OwnBodyLayers.CuriosSlotFilter {
    @Inject(method = "lambda$render$1(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IFFFFFFLjava/lang/String;Ltop/theillusivec4/curios/api/type/inventory/ICurioStacksHandler;)V",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void castlelib$ownBodySlots(LivingEntity entity, PoseStack pose, MultiBufferSource buffers, int light, float a, float b, float c, float d, float e, float f,
                                        String slot, ICurioStacksHandler handler, CallbackInfo ci) {
        if (OwnBodyDraw.worldDrawing() && !OwnBodyLayers.curiosSlotShown(slot)) ci.cancel();
    }
}
