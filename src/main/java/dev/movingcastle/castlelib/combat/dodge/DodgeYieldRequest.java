package dev.movingcastle.castlelib.combat.dodge;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * PROVISIONAL(backstep-v2-window) serverbound, empty: the local player's backstep yielded (movement or a blow after its feet-down marker stopped its clip on the owner's client).
 * {@link Dodge#backstepYield} checks the player's backstep is running and past the marker, then sends the trackers a release of the {@code castlelib:dodge} signal
 * ({@code AnimSignalNet.cancelToTrackers}, duration 0, the backstep's argument), which stops the same clip on their clients. Anything else is ignored and nothing is sent back.
 */
public record DodgeYieldRequest() implements CustomPacketPayload {
    public static final DodgeYieldRequest INSTANCE = new DodgeYieldRequest();
    public static final Type<DodgeYieldRequest> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "dodge_yield"));
    public static final StreamCodec<ByteBuf, DodgeYieldRequest> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<DodgeYieldRequest> type() {
        return TYPE;
    }

    @EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        private Registration() {
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToServer(TYPE, STREAM_CODEC, (payload, context) -> Dodge.backstepYield(context.player()));
        }
    }
}
