package dev.movingcastle.castlelib.combat.use;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.anim.AnimSignalWiring;
import dev.movingcastle.castlelib.api.anim.AnimSignals;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * lq-344 S3r (PROVISIONAL(release-signal)): the server half of {@code castlelib:release}. {@code LivingEntity.releaseUsingItem}
 * posts {@code LivingEntityUseItemEvent.Stop} (via {@code EventHooks.onUseItemStop}) and, if it is not cancelled, calls
 * {@code ItemStack.releaseUsing}. One listener, nothing per tick: the signal goes to the player's trackers only (the player's own
 * client delivers it locally, {@code ReleaseClient}). Players only; a cancelled Stop sends nothing.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class UseReleaseSignals {
    private UseReleaseSignals() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onStop(LivingEntityUseItemEvent.Stop event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide()) return;
        AnimSignals.sendToTrackers(player, AnimSignalWiring.RELEASE, AnimSignalWiring.ONE_SHOT_TICKS,
                UseRelease.of(player, event.getItem(), event.getDuration()));
    }
}
