package dev.movingcastle.castlelib.mobcast;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Clientbound: a caster starts (ticks &gt; 0) or stops (ticks 0) telegraphing a move from one hand. */
public record TelegraphPayload(int mobId, CastHand hand, int rgb, int ticks) implements CustomPacketPayload {
    public static final Type<TelegraphPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "telegraph"));
    public static final StreamCodec<ByteBuf, TelegraphPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TelegraphPayload::mobId,
            ByteBufCodecs.idMapper(i -> CastHand.values()[i], CastHand::ordinal), TelegraphPayload::hand,
            ByteBufCodecs.INT, TelegraphPayload::rgb,
            ByteBufCodecs.VAR_INT, TelegraphPayload::ticks,
            TelegraphPayload::new);

    @Override
    public Type<TelegraphPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC,
                (payload, context) -> dev.movingcastle.castlelib.client.TelegraphRenderer.handle(payload));
    }
}
