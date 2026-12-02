package dev.movingcastle.castlelib.physiology;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * {@code castlelib:consume_band} (part 2c1): the consumption band byte ({@link BodyAlcohol#consumeByte}: bits 0-2 the BAC
 * band, bit 3 the hangover) and the overworld game tick it is expected to end (-1 unknown), to the player and everyone
 * tracking it, on change only. The client draws its own cues from it (look work, not in 2c1).
 */
public record ConsumeBandPayload(int entityId, byte band, long until) implements CustomPacketPayload {
    public static final Type<ConsumeBandPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "consume_band"));
    public static final StreamCodec<ByteBuf, ConsumeBandPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ConsumeBandPayload::entityId,
            ByteBufCodecs.BYTE, ConsumeBandPayload::band,
            ByteBufCodecs.VAR_LONG, ConsumeBandPayload::until,
            ConsumeBandPayload::new);

    @Override
    public Type<ConsumeBandPayload> type() {
        return TYPE;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC, (payload, context) ->
                ConsumeBand.receive(payload.entityId(), context.player().getId() == payload.entityId(), payload.band(),
                        payload.until()));
    }
}
