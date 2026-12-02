package dev.movingcastle.castlelib.physiology;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** {@code castlelib:body_band}, to the player and everyone tracking it, on change only (design §6.1). */
public record BodyBandPayload(int entityId, byte band) implements CustomPacketPayload {
    public static final Type<BodyBandPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "body_band"));
    public static final StreamCodec<ByteBuf, BodyBandPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, BodyBandPayload::entityId,
            ByteBufCodecs.BYTE, BodyBandPayload::band,
            BodyBandPayload::new);

    @Override
    public Type<BodyBandPayload> type() {
        return TYPE;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC, (payload, context) ->
                BodyBand.receive(payload.entityId(), context.player().getId() == payload.entityId(), payload.band()));
    }
}
