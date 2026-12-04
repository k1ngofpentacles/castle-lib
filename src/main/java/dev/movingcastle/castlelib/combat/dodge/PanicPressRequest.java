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
 * Serverbound, empty (lq-375): the local player pressed dodge during hitstun and no press was buffered yet for this stun. Handled by
 * {@link Dodge#panicPress}: the trackers get {@code castlelib:panic_press}; anything else is ignored and nothing is sent back.
 */
public record PanicPressRequest() implements CustomPacketPayload {
    public static final PanicPressRequest INSTANCE = new PanicPressRequest();
    public static final Type<PanicPressRequest> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "panic_press"));
    public static final StreamCodec<ByteBuf, PanicPressRequest> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<PanicPressRequest> type() {
        return TYPE;
    }

    @EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        private Registration() {
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            event.registrar("1").playToServer(TYPE, STREAM_CODEC, (payload, context) -> Dodge.panicPress(context.player()));
        }
    }
}
