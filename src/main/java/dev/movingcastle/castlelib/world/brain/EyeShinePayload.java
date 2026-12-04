package dev.movingcastle.castlelib.world.brain;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * lq-333 p2c, clientbound, sent only through {@link BrainPayloads#send}: the scavengers of a gathering whose eyes shine in the dark
 * ({@code on}), until a game time, or no longer ({@code off}). {@code maxLight} is the most light at the eyes that still shows the
 * shine (PROVISIONAL(wb-t9); the client has no server data, so it travels here). Part p2d draws it; this part only keeps it.
 */
public record EyeShinePayload(int[] ids, long untilGameTime, boolean on, byte maxLight) implements CustomPacketPayload {
    public static final Type<EyeShinePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "world_brain/eye_shine"));
    public static final StreamCodec<ByteBuf, EyeShinePayload> STREAM_CODEC = StreamCodec.of(EyeShinePayload::write, EyeShinePayload::read);

    /** Ids per payload; the writer and the reader cap at the same count, so the fields after the ids stay aligned. */
    static final int MAX_IDS = 64;

    private static void write(ByteBuf buf, EyeShinePayload p) {
        int n = Math.min(p.ids.length, MAX_IDS);
        ByteBufCodecs.VAR_INT.encode(buf, n);
        for (int i = 0; i < n; i++) {
            ByteBufCodecs.VAR_INT.encode(buf, p.ids[i]);
        }
        ByteBufCodecs.VAR_LONG.encode(buf, p.untilGameTime);
        buf.writeBoolean(p.on);
        buf.writeByte(p.maxLight);
    }

    private static EyeShinePayload read(ByteBuf buf) {
        int n = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX_IDS);
        int[] ids = new int[n];
        for (int i = 0; i < n; i++) {
            ids[i] = ByteBufCodecs.VAR_INT.decode(buf);
        }
        long until = ByteBufCodecs.VAR_LONG.decode(buf);
        boolean on = buf.readBoolean();
        byte light = buf.readByte();
        return new EyeShinePayload(ids, until, on, light);
    }

    @Override
    public Type<EyeShinePayload> type() {
        return TYPE;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC,
                (payload, context) -> dev.movingcastle.castlelib.world.brain.client.EyeShineClient.handle(payload));
    }
}
