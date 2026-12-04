package dev.movingcastle.castlelib.mixin.combat;

import dev.movingcastle.castlelib.combat.window.PerfectBlock;
import dev.movingcastle.castlelib.feature.CastleLibFeatures;
import dev.movingcastle.castlelib.feature.Feature;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Perfect-block reward C-2 (user, 2026-12-01): an axe hit inside the perfect-block window does not disable the shield.
 * Vanilla 1.21.1 path: {@code LivingEntity.hurt} -> {@code Player.blockUsingShield} -> {@code disableShield()}. No event
 * covers it. {@link PerfectBlock#blocked} marks the defender; the mark is consumed here, or cleared when
 * {@code blockUsingShield} returns (same hurt call).
 */
@Mixin(value = Player.class, remap = false)
public abstract class PlayerDisableShieldMixin {
    @Inject(method = "disableShield()V", at = @At("HEAD"), cancellable = true)
    private void castlelib$keepShieldOnPerfectBlock(CallbackInfo ci) {
        if (!CastleLibFeatures.enabled(Feature.COMBAT_WINDOWS)) {
            return;
        }
        if (PerfectBlock.consumeShieldKept((Player) (Object) this)) {
            ci.cancel();
        }
    }

    /**
     * lq-344 S4: a shield disable sends {@code castlelib:guard_broken} (a hold) to the player and its trackers for vanilla's cooldown.
     * {@code Player.disableShield()V} (javap, NeoForm 1.21.1): {@code getCooldowns().addCooldown(useItem.getItem(), 100)}, {@code stopUsingItem()},
     * entity event 30. Not reached when the HEAD inject above cancels (a perfect block keeps the shield).
     */
    @Inject(method = "disableShield()V", at = @At("TAIL"), require = 0)
    private void castlelib$guardBroken(CallbackInfo ci) {
        Player self = (Player) (Object) this;
        if (!self.level().isClientSide()) {
            dev.movingcastle.castlelib.api.anim.AnimSignals.send(self, dev.movingcastle.castlelib.anim.AnimSignalWiring.GUARD_BROKEN,
                    SHIELD_DISABLE_TICKS, 0);
        }
    }

    /** The cooldown {@code Player.disableShield()} puts on the shield (the literal 100 in vanilla's method). */
    private static final int SHIELD_DISABLE_TICKS = 100;

    @Inject(method = "blockUsingShield(Lnet/minecraft/world/entity/LivingEntity;)V", at = @At("RETURN"))
    private void castlelib$clearShieldKept(LivingEntity attacker, CallbackInfo ci) {
        if (!CastleLibFeatures.enabled(Feature.COMBAT_WINDOWS)) {
            return;
        }
        PerfectBlock.clearShieldKept();
    }
}
