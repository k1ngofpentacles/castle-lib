package dev.movingcastle.castlelib.mixin.client.rig;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import dev.movingcastle.castlelib.client.anim.AnimFirstPersonHand;
import dev.movingcastle.castlelib.client.anim.AnimPlayer;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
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

    /**
     * lq-344 S3b: swing suppression, first person. {@code renderArmWithItem}'s swing progress (the fifth argument, the third float:
     * partialTicks, pitch, swingProgress, equippedProgress; vanilla ItemInHandRenderer.java:384, called with {@code f4} / {@code f6}
     * from :338 / :345) reads 0 for a hand whose arm group a {@code suppress_swing} clip holds. A swing with no such clip keeps vanilla's.
     */
    @ModifyVariable(method = RENDER_ARM, at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private float castlelib$noSwing(float swing, AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand) {
        if (swing != 0F && AnimPlayer.suppressesSwing(player, hand == InteractionHand.MAIN_HAND ? AnimMask.G_MAIN_ARM : AnimMask.G_OFF_ARM, true, partialTick)) return 0F;
        return swing;
    }

    /**
     * lq-344 S3b: the attack-strength dip hold. {@code ItemInHandRenderer.tick} (:556) moves {@code mainHandHeight} toward
     * {@code f*f*f} with {@code f = localplayer.getAttackStrengthScale(1.0F)} (:574, 0.4 a tick at most). That read returns 1 while a
     * {@code suppress_swing} clip holds the local player's main arm group, so the height stays full; the equip drop on an item change
     * is the {@code requipM} term and is untouched. When the clip ends vanilla's own 0.4-a-tick limit takes over, so there is no pop.
     */
    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getAttackStrengthScale(F)F"))
    private float castlelib$holdStrength(LocalPlayer player, float adjust, Operation<Float> original) {
        if (AnimPlayer.suppressesSwing(player, AnimMask.G_MAIN_ARM, true, 1F)) return 1F;
        return original.call(player, adjust);
    }

    private static final String REEQUIP = "Lnet/neoforged/neoforge/client/ClientHooks;shouldCauseReequipAnimation(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;I)Z";

    /**
     * lq-344 S3t (DECIDED(release-signal)): {@code hide_item}, first person. {@code renderArmWithItem}'s stack argument (the only
     * ItemStack) reads empty while a {@code hide_item} clip hides this hand's item, so vanilla draws the bare arm the clip animates
     * (an empty off hand draws nothing, as in vanilla). The stack here is the renderer's cached one, tested as drawn.
     */
    @ModifyVariable(method = RENDER_ARM, at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private ItemStack castlelib$hideItem(ItemStack stack, AbstractClientPlayer player, float partialTick, float pitch, InteractionHand hand) {
        if (AnimPlayer.itemHidden(player, hand, stack, partialTick)) return ItemStack.EMPTY;
        return stack;
    }

    /**
     * lq-344 S3t: {@code suppress_equip}. {@code ItemInHandRenderer.tick} calls {@code ClientHooks.shouldCauseReequipAnimation(old, new, slot)}
     * twice, main hand first (javap offset 127), off hand second (offset 138); each answers false while a clip with the field holds that
     * hand's arm group on the local player. After the clip, vanilla as before.
     *
     * <p>lq-380 (USER decisions.md:748): a blocking shield stays in view. Each also answers false when the local player is blocking with
     * that hand and the stack changed by damage alone ({@link dev.movingcastle.castlelib.combat.use.ShieldHold#keepsUp}); for the main
     * hand only while the selected slot is the one seen last tick (the off hand's slot is always -1). Idle: a slot compare and
     * {@code isUsingItem}.
     */
    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE", target = REEQUIP, ordinal = 0))
    private boolean castlelib$noEquipMain(ItemStack from, ItemStack to, int slot, Operation<Boolean> original) {
        net.minecraft.client.player.LocalPlayer p = net.minecraft.client.Minecraft.getInstance().player;
        boolean sameSlot = slot == castlelib$lastMainSlot;
        castlelib$lastMainSlot = slot;
        if (p != null && AnimPlayer.suppressesEquip(p, AnimMask.G_MAIN_ARM)) return false;
        if (p != null && sameSlot && dev.movingcastle.castlelib.combat.use.ShieldHold.keepsUp(p, InteractionHand.MAIN_HAND, from, to)) return false;
        return original.call(from, to, slot);
    }

    /** lq-380: the selected slot at the last main-hand check (a slot change is a real swap and dips). */
    @org.spongepowered.asm.mixin.Unique
    private static int castlelib$lastMainSlot = -1;

    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE", target = REEQUIP, ordinal = 1))
    private boolean castlelib$noEquipOff(ItemStack from, ItemStack to, int slot, Operation<Boolean> original) {
        net.minecraft.client.player.LocalPlayer p = net.minecraft.client.Minecraft.getInstance().player;
        if (p != null && AnimPlayer.suppressesEquip(p, AnimMask.G_OFF_ARM)) return false;
        if (p != null && dev.movingcastle.castlelib.combat.use.ShieldHold.keepsUp(p, InteractionHand.OFF_HAND, from, to)) return false;
        return original.call(from, to, slot);
    }

    /**
     * lq-379 part b, PROVISIONAL(fp-body-fov): with {@code own_body_view = squeeze} every vertex this hand draws (arm, held item, ward
     * flash) goes through {@link dev.movingcastle.castlelib.client.rig.OwnBodySqueeze}, the sheet-0 "A" squeeze. The buffer source is
     * the method's only MultiBufferSource argument. today / c80: one volatile read, no wrapper.
     */
    @ModifyVariable(method = RENDER_ARM, at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private MultiBufferSource castlelib$squeezeBuffers(MultiBufferSource buffers) {
        if (dev.movingcastle.castlelib.rig.anim.AnimBodyView.ownView() != dev.movingcastle.castlelib.rig.anim.AnimBodyView.OwnView.SQUEEZE) return buffers;
        return dev.movingcastle.castlelib.client.rig.OwnBodySqueeze.wrap(buffers);
    }

    /**
     * PROVISIONAL(c80-hand-frame) (lq-406 G3b, display only): a forearm-held item (the strapped shield) is drawn from its base model in a
     * third-person-hand context, so {@code shield_blocking.json}'s own display does not move the plate off the forearm. Both views draw through
     * {@code renderItem}; {@link dev.movingcastle.castlelib.client.rig.RigHoldModel} carries the flag to {@code ItemRendererBaseModelMixin}.
     */
    @Inject(method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"))
    private void castlelib$baseModelBegin(LivingEntity entity, ItemStack stack, ItemDisplayContext context, boolean left, PoseStack pose,
                                          MultiBufferSource buffers, int light, CallbackInfo ci) {
        dev.movingcastle.castlelib.client.rig.RigHoldModel.begin(context, stack);
    }

    @Inject(method = "renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("RETURN"))
    private void castlelib$baseModelEnd(LivingEntity entity, ItemStack stack, ItemDisplayContext context, boolean left, PoseStack pose,
                                        MultiBufferSource buffers, int light, CallbackInfo ci) {
        dev.movingcastle.castlelib.client.rig.RigHoldModel.end();
    }

    /**
     * lq-440 part D (lq-442), PROVISIONAL(own-body-look-down): the own body, drawn at the head of the hand pass. {@code renderHandsWithItems} (vanilla
     * ItemInHandRenderer.java:320, public, called from GameRenderer.java:951) starts by reading the attack and the pitch and then rotates the stack by
     * 0.1 of the view lag (:330-333); this runs before those rotations, so the sway does not move the body, and after the hurt and view bobs the
     * caller put on the stack, so the body moves with the world. The stack the caller passes is the hand pass's eye space.
     */
    @Inject(method = "renderHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/player/LocalPlayer;I)V",
            at = @At("HEAD"))
    private void castlelib$ownBody(float partialTick, PoseStack pose, MultiBufferSource.BufferSource buffers, LocalPlayer player, int light, CallbackInfo ci) {
        dev.movingcastle.castlelib.client.rig.OwnBodyDraw.draw(player, partialTick, pose, buffers, light);
    }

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
        dev.movingcastle.castlelib.client.combat.ShieldFace.firstPersonHandFrame(player, hand, pose); // lq-378: the blocking shield's hand frame
        AnimFirstPersonHand.applyBodyView(pose, player, hand); // lq-379: c80's arm placement (nothing with today)
        AnimFirstPersonHand.apply(pose, hand, partialTick);
    }

    /**
     * lq-214 P2b: the held item's track. Vanilla {@code renderArmWithItem} draws the item with {@code this.renderItem(...)} at :449
     * (crossbow branch, after {@code applyItemArmTransform}/{@code applyItemArmAttackTransform} :441-442 or the use transform :415-435)
     * and :541 (every other item, after the use/spin/swing transforms :460-539, incl. {@code applyItemArmTransform} :537-538). One
     * injector with no ordinal runs at both, so the offset lands in the frame vanilla draws the item in.
     */
    @WrapOperation(method = RENDER_ARM, require = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void castlelib$heldTrack(ItemInHandRenderer self, LivingEntity entity, ItemStack stack, ItemDisplayContext context, boolean left,
                                     PoseStack pose, MultiBufferSource buffers, int light, Operation<Void> original,
                                     @Local(argsOnly = true) InteractionHand hand, @Local(argsOnly = true, ordinal = 0) float partialTick) {
        // PROVISIONAL(c80-hand-frame) (lq-406 G1a, USER decisions.md:809): under c80 the own arm is drawn first and the item is drawn from
        // the arm's hand frame with the third person's display context, as the wand is; vanilla's item draw (this call, first-person context)
        // is skipped for that hand. today and squeeze: begin() is one enum read and returns false, vanilla's draw runs untouched.
        // lq-440 part D: a posed hand's arm and item are the own body's (drawn at the head of the hand pass); nothing is drawn here for it
        if (entity instanceof AbstractClientPlayer own0 && dev.movingcastle.castlelib.client.rig.OwnBodyDraw.replaces(own0, hand, stack)) return;
        if (entity instanceof AbstractClientPlayer player && dev.movingcastle.castlelib.client.anim.AnimOwnArmDraw.begin(player, hand, stack, pose, buffers, light, partialTick)) {
            // F1 (triage 0.9.3): end() runs even if a record or the item draw throws (carry pose cleared, push popped)
            try {
                if (player instanceof net.minecraft.client.player.LocalPlayer own) {
                    dev.movingcastle.castlelib.client.cast.CastTip.recordFirstPerson(own, hand, stack, pose, partialTick, true); // the tip, from the frame it is drawn in
                    dev.movingcastle.castlelib.client.combat.ShieldFace.recordFirstPerson(own, hand, stack, pose, partialTick, true);
                }
                original.call(self, entity, stack, dev.movingcastle.castlelib.client.anim.AnimOwnArmDraw.context(), dev.movingcastle.castlelib.client.anim.AnimOwnArmDraw.left(), pose, buffers, light);
            } finally {
                dev.movingcastle.castlelib.client.anim.AnimOwnArmDraw.end(pose);
            }
            return;
        }
        if (entity instanceof net.minecraft.client.player.LocalPlayer own) {
            dev.movingcastle.castlelib.client.cast.CastTip.recordFirstPerson(own, hand, stack, pose, partialTick); // lq-214 P2c: the drawn tip, in the world
            dev.movingcastle.castlelib.client.combat.ShieldFace.recordFirstPerson(own, hand, stack, pose, partialTick); // lq-378: the blocking shield's face
        }
        original.call(self, entity, stack, context, left, pose, buffers, light);
    }
}
