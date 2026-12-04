package dev.movingcastle.castlelib.mixin.combat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.movingcastle.castlelib.combat.strike.Strikes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Strike wind-up (lq-344 S3a, design castle-lib-strike-windup section 3): the one wrap around the single
 * {@code player.attack(entity)} call of the interact packet's handler. That handler is the anonymous class
 * compiled as {@code ServerGamePacketListenerImpl$1} inside {@code handleInteract}
 * (NeoForm 1.21.1 sources :1560, :1595-1614, the call at :1607; {@code javap} on the NeoForm jar: {@code $1} implements
 * {@code ServerboundInteractPacket$Handler}, its {@code onAttack()V} holds one {@code invokevirtual ServerPlayer.attack}).
 * {@code require = 0}: if it does not apply (another version, another mod on the same call), {@link Strikes#wrapApplied()}
 * is false, one line is logged at server start, and no strike is ever queued (fail closed).
 */
@Mixin(targets = "net.minecraft.server.network.ServerGamePacketListenerImpl$1", remap = false)
public abstract class InteractAttackMixin {
    @WrapOperation(method = "onAttack()V", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;attack(Lnet/minecraft/world/entity/Entity;)V"))
    private void castlelib$strikeWrap(ServerPlayer player, Entity target, Operation<Void> original) {
        if (!Strikes.intercept(player, target)) {
            boolean completed = false;
            try {
                original.call(player, target);
                completed = true;
            } finally {
                Strikes.afterInstant(player, completed); // lq-393a: a throw in vanilla's attack leaves no instant-crit mark set
            }
        }
    }
}
