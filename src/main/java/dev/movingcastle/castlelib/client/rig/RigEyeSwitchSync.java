package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.client.anim.AnimClientConfig;
import dev.movingcastle.castlelib.rig.EyeSwitchPayload;
import dev.movingcastle.castlelib.rig.RigEyeSwitch;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** lq-440 part B (client): writes the own {@code eye_on_neck} setting to {@link RigEyeSwitch} and tells the server, at login and on change. */
@EventBusSubscriber(modid = CastleLib.MODID, value = Dist.CLIENT)
public final class RigEyeSwitchSync {
    private RigEyeSwitchSync() {
    }

    /** Call when the setting changes or loads; does nothing outside a world (the login event covers that). */
    public static void push() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        send(mc, mc.player.getUUID());
    }

    private static void send(Minecraft mc, java.util.UUID id) {
        boolean on = AnimClientConfig.eyeOnNeckEffective(); // one-pass own body: under c80 with the own body on, the pick and the server's reach start from the face eye's axis too
        RigEyeSwitch.set(id, on);
        if (mc.getConnection() != null && mc.getConnection().hasChannel(EyeSwitchPayload.TYPE)) {
            PacketDistributor.sendToServer(new EyeSwitchPayload(on));
        }
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        send(Minecraft.getInstance(), event.getPlayer().getUUID());
    }
}
