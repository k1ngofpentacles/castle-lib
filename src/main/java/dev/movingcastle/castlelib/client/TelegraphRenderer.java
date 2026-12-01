package dev.movingcastle.castlelib.client;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.mobcast.CastHand;
import dev.movingcastle.castlelib.mobcast.TelegraphPayload;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.joml.Vector3f;

/**
 * Placeholder telegraph: two dust particles a client tick at the casting hand. One class on purpose, so the
 * look work can replace it whole. Keeps {@code mobId -> (hand, rgb, ticksLeft)}.
 */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class TelegraphRenderer {
    private TelegraphRenderer() {}

    private static final class Entry {
        CastHand hand;
        int rgb;
        int ticksLeft;
    }

    private static final Map<Integer, Entry> ACTIVE = new HashMap<>();

    /** Called on the main thread by the payload handler. Ticks 0 stops the drawing. */
    public static void handle(TelegraphPayload payload) {
        if (payload.ticks() <= 0) {
            ACTIVE.remove(payload.mobId());
            return;
        }
        Entry entry = new Entry();
        entry.hand = payload.hand();
        entry.rgb = payload.rgb();
        entry.ticksLeft = payload.ticks();
        ACTIVE.put(payload.mobId(), entry);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            ACTIVE.clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        Iterator<Map.Entry<Integer, Entry>> it = ACTIVE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Entry> e = it.next();
            Entry entry = e.getValue();
            Entity mob = level.getEntity(e.getKey());
            if (mob == null || !mob.isAlive() || --entry.ticksLeft < 0) {
                it.remove();
                continue;
            }
            // Facing is (-sin, cos), so the right side is (-cos, -sin). Main and bracelet draw right, off draws left.
            double yaw = Math.toRadians(mob instanceof LivingEntity living ? living.yBodyRot : mob.getYRot());
            double side = entry.hand == CastHand.OFF ? -0.4 : 0.4;
            double x = mob.getX() - Math.cos(yaw) * side;
            double z = mob.getZ() - Math.sin(yaw) * side;
            double y = mob.getY() + mob.getBbHeight() * 0.6;
            Vector3f colour = new Vector3f(((entry.rgb >> 16) & 255) / 255f, ((entry.rgb >> 8) & 255) / 255f, (entry.rgb & 255) / 255f);
            for (int i = 0; i < 2; i++) {
                level.addParticle(new DustParticleOptions(colour, 1f), x, y, z, 0, 0, 0);
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
    }
}
