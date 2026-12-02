package dev.movingcastle.castlelib.mixin.combat;

import dev.movingcastle.castlelib.physiology.BodyBlood;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Part 2c2 (§9.4.1): while the gut infection is in its illness, food exhaustion x1.2. NeoForge 1.21.1 has no event for
 * {@code Player.causeFoodExhaustion(F)V} (every vanilla exhaustion source goes through it). Rides the optional combat config
 * (a miss only loses the x1.2). The scale is 1 for anyone not ill, read without a body write.
 */
@Mixin(value = Player.class, remap = false)
public abstract class PlayerFoodExhaustionMixin {
    @ModifyVariable(method = "causeFoodExhaustion(F)V", at = @At("HEAD"), argsOnly = true)
    private float castlelib$illExhaustion(float exhaustion) {
        if (exhaustion <= 0f) {
            return exhaustion;
        }
        return exhaustion * BodyBlood.exhaustionScale((Player) (Object) this);
    }
}
