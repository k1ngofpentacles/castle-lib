package dev.movingcastle.castlelib.mixin.client.rig;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.movingcastle.castlelib.client.anim.AnimFirstPersonHand;
import dev.movingcastle.castlelib.client.anim.AnimHeldItem;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * lq-214 P2: the clip's first-person hand. Vanilla {@code ItemInHandRenderer.renderArmWithItem} (NeoForge 21.1.265 sources :384, private)
 * draws one hand: {@code pushPose} :399, then the arm (empty main hand, :402) or the held item, then the matching pop at its end.
 * Injecting just after that {@code pushPose} puts the clip's offset inside this hand's push/pop, before vanilla's own arm transform, so
 * nothing leaks to the other hand (a {@code RenderHandEvent} listener shares one pose stack between both hands and cannot).
 * {@code first_person.hide} cancels the whole call (arm and item of that hand) at its head, as cancelling the hand event would.
 * Idle: one volatile boolean read.
 */
@Mixin(value = ItemInHandRenderer.class, remap = false)
public abstract class ItemInHandRendererHandMixin {
    private static final String RENDER_ARM = "renderArmWithItem(Lnet/minecraft/client/player/AbstractClientPlayer;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Inject(method = RENDER_ARM, at = @At("HEAD"), cancellable = true)
    private void castlelib$hideHand(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing,
                                    ItemStack stack, float equip, PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        // lq-344 (castle-lib-anim's finding 2): first-person state rows. RigPose.afterFirstPersonSetupAnim only runs for an empty
        // main hand (vanilla reaches renderPlayerArm only then), so with a held item no row ran in first person; this hand call
        // runs with or without an item, before the hide check so a row clip that hides a hand applies this frame. Once per tick.
        if (dev.movingcastle.castlelib.client.anim.AnimStateRows.ON) dev.movingcastle.castlelib.client.anim.AnimStateRows.watch(player, true, partialTick);
        if (AnimFirstPersonHand.hidden(hand, partialTick)) ci.cancel();
    }

    @Inject(method = RENDER_ARM, at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", shift = At.Shift.AFTER, ordinal = 0))
    private void castlelib$handOffset(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing,
                                      ItemStack stack, float equip, PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        dev.movingcastle.castlelib.client.cast.CastTip.firstPersonHandFrame(player, hand, pose); // lq-214 P2c: the tip's frame, before our offset
        AnimFirstPersonHand.apply(pose, hand, partialTick);
    }

    /**
     * lq-214 P2b: the held item's track. Vanilla {@code renderArmWithItem} draws the item with {@code this.renderItem(...)} at :449
     * (crossbow branch, after {@code applyItemArmTransform}/{@code applyItemArmAttackTransform} :441-442 or the use transform :415-435)
     * and :541 (every other item, after the use/spin/swing transforms :460-539, incl. {@code applyItemArmTransform} :537-538). One
     * injector with no ordinal runs at both, so the offset lands in the frame vanilla draws the item in.
     */
    @Inject(method = RENDER_ARM, require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void castlelib$heldTrack(AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand, float swing,
                                    ItemStack stack, float equip, PoseStack pose, MultiBufferSource buffers, int light, CallbackInfo ci) {
        AnimHeldItem.applyFirstPerson(player, hand, pose, partialTick);
        if (player instanceof net.minecraft.client.player.LocalPlayer own) {
            dev.movingcastle.castlelib.client.cast.CastTip.recordFirstPerson(own, hand, stack, pose, partialTick); // lq-214 P2c: the drawn tip, in the world
        }
    }
}
