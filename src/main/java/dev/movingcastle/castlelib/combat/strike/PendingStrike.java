package dev.movingcastle.castlelib.combat.strike;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * One queued strike (about 64 bytes, dropped at the landing: design section 9). {@code ticker} is the attacker's
 * attack-strength ticker as it was before the click; {@code side} the bit sent with its {@code strike} signal.
 */
public record PendingStrike(ServerPlayer attacker, LivingEntity target, ServerLevel level, ItemStack stack, int ticker, int side,
                            long due) {
}
