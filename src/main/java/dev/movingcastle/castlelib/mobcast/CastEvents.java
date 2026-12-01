package dev.movingcastle.castlelib.mobcast;

import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** Game-bus hooks of the mob casting API: kit cache, attach on join, hurt trigger. */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class CastEvents {
    private CastEvents() {}

    /** Fires after datapack and registry sync on both sides. */
    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        CastKits.clearCache();
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Mob mob)) {
            return;
        }
        if (CastKits.kitFor(mob).isEmpty()) {
            return;
        }
        CastKits.attach(mob);
        if (!event.loadedFromDisk()) {
            CastKits.equip(mob);
        }
    }

    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof Mob mob && !mob.level().isClientSide()) {
            CastKits.onHurt(mob);
        }
    }
}
