package dev.movingcastle.castlelib.combat.dodge;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Serverbound: the local player dodged in world direction ({@code dx}, {@code dz}) (the client has already moved itself).
 * Handled on the server main thread by {@link Dodge#handle}; a rejected request sends nothing back.
 */
public record DodgeRequest(float dx, float dz) implements CustomPacketPayload {
    public static final Type<DodgeRequest> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "dodge"));
    public static final StreamCodec<ByteBuf, DodgeRequest> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, DodgeRequest::dx,
            ByteBufCodecs.FLOAT, DodgeRequest::dz,
            DodgeRequest::new);

    @Override
    public Type<DodgeRequest> type() {
        return TYPE;
    }

    @EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        private Registration() {
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            // registrar default thread is MAIN: the handler runs on the server thread
            event.registrar("1").playToServer(TYPE, STREAM_CODEC,
                    (payload, context) -> Dodge.handle(context.player(), payload.dx(), payload.dz()));
        }
    }
}
