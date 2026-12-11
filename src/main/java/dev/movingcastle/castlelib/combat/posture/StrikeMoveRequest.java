package dev.movingcastle.castlelib.combat.posture;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Serverbound (combat slice 1c; design 3.5): the movement input at an attack click on a living target with a posture weapon in hand,
 * sent just before the interact packet, as {@link dev.movingcastle.castlelib.combat.dodge.DodgeRequest} sends the dodge direction.
 * One byte: forward 1, back 2, left 4, right 8, sprint 16. Handled on the server main thread by {@link StrikeMovement#handle}; the
 * server validates it against the player's velocity and sprint flag when the click arrives, and sends nothing back.
 */
public record StrikeMoveRequest(int bits) implements CustomPacketPayload {
    public static final Type<StrikeMoveRequest> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "strike_move"));
    public static final StreamCodec<ByteBuf, StrikeMoveRequest> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> buf.writeByte(p.bits & 31), buf -> new StrikeMoveRequest(buf.readUnsignedByte() & 31));

    public StrikeMoveRequest(StrikeMovement.Claim claim) {
        this(claim.bits());
    }

    public StrikeMovement.Claim claim() {
        return StrikeMovement.Claim.ofBits(bits);
    }

    @Override
    public Type<StrikeMoveRequest> type() {
        return TYPE;
    }

    @EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        private Registration() {
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            // registrar default thread is MAIN: the handler runs on the server thread
            event.registrar("1").playToServer(TYPE, STREAM_CODEC, (payload, context) -> {
                if (context.player() instanceof net.minecraft.server.level.ServerPlayer player) {
                    StrikeMovement.handle(player, payload.claim());
                }
            });
        }
    }
}
