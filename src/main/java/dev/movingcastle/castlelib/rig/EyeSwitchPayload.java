package dev.movingcastle.castlelib.rig;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * lq-440 part B, serverbound: the sender's {@code eye_on_neck} setting, at login and whenever it changes. The server stores it in
 * {@link RigEyeSwitch} so its reach checks use the same eye point as the client's pick. Nothing is sent back.
 */
public record EyeSwitchPayload(boolean on) implements CustomPacketPayload {
    public static final Type<EyeSwitchPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "eye_switch"));
    public static final StreamCodec<ByteBuf, EyeSwitchPayload> STREAM_CODEC =
            ByteBufCodecs.BOOL.map(EyeSwitchPayload::new, EyeSwitchPayload::on);

    @Override
    public Type<EyeSwitchPayload> type() {
        return TYPE;
    }

    @EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        private Registration() {
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToServer(TYPE, STREAM_CODEC,
                    (payload, context) -> RigEyeSwitch.set(context.player().getUUID(), payload.on()));
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID)
    public static final class Events {
        private Events() {
        }

        @SubscribeEvent
        public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
            RigEyeSwitch.forget(event.getEntity().getUUID());
        }
    }
}
