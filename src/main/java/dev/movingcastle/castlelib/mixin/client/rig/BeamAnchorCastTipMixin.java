package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.cast.CastTip;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * lq-197 part 3: the host's channelled beams start at the drawn wand tip while a cast pose plays. Soft: named by string,
 * {@link Pseudo}, {@code require = 0} (a miss leaves the host's hip point). Signature checked against Thaumaturge 1.1.1:
 * {@code public static Vec3 castPoint(LivingEntity caster, float partialTick)} in
 * {@code client.effect.instance.BeamAnchor}. Idle cost: one map lookup ({@code CastTip.tip} returns at once without a cast
 * state). The host's main-arm/used-hand rule is mirrored by asking the used hand, else the main hand.
 */
@Pseudo
@Mixin(targets = "com.leclowndu93150.thaumaturge.client.effect.instance.BeamAnchor", remap = false)
public abstract class BeamAnchorCastTipMixin {
    @Inject(method = "castPoint(Lnet/minecraft/world/entity/LivingEntity;F)Lnet/minecraft/world/phys/Vec3;", require = 0,
            remap = false, cancellable = true, at = @At("RETURN"))
    private static void castlelib$castTip(LivingEntity caster, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        InteractionHand hand = caster.isUsingItem() ? caster.getUsedItemHand() : InteractionHand.MAIN_HAND;
        Vec3 tip = CastTip.tip(caster, hand, partialTick);
        if (tip != null) cir.setReturnValue(tip);
    }
}
