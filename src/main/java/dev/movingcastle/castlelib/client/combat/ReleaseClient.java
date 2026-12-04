package dev.movingcastle.castlelib.client.combat;

import dev.movingcastle.castlelib.anim.AnimSignalWiring;
import dev.movingcastle.castlelib.client.anim.AnimSignalClient;
import dev.movingcastle.castlelib.combat.use.UseRelease;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * lq-344 S3r (PROVISIONAL(release-signal)): the user's own client delivers {@code castlelib:release} locally when its own item use
 * ends by release (the server never echoes it to the user), so both views start from one signal with no round trip. One listener,
 * nothing per tick. Registered from {@link StrikeClient#init()}.
 */
public final class ReleaseClient {
    private ReleaseClient() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, LivingEntityUseItemEvent.Stop.class, ReleaseClient::onStop);
    }

    private static void onStop(LivingEntityUseItemEvent.Stop event) {
        if (!(event.getEntity() instanceof Player player) || !player.level().isClientSide() || player != Minecraft.getInstance().player) return;
        AnimSignalClient.deliverLocal(player, AnimSignalWiring.RELEASE, AnimSignalWiring.ONE_SHOT_TICKS,
                UseRelease.of(player, event.getItem(), event.getDuration()));
    }
}
