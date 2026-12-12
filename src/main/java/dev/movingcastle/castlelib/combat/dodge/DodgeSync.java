package dev.movingcastle.castlelib.combat.dodge;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * PROVISIONAL(dodge-roll-v1) (part 5b): the two clientbound payloads of the dodge. {@link DataPayload} carries {@link DodgeData}'s three numbers at login and
 * on {@code /reload} (the same moment as the animation tables); {@link AcceptPayload} goes to the owner when the server accepts its dodge, with the
 * cooldown the server stamped (physiology scaled), so the client's cooldown equals the server's. A refusal still sends nothing.
 */
public final class DodgeSync {
    private DodgeSync() {
    }

    /** The data file's numbers. */
    public record DataPayload(int cooldown, int iframes, double pushScale) implements CustomPacketPayload {
        public static final Type<DataPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "dodge_data"));
        public static final StreamCodec<ByteBuf, DataPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, DataPayload::cooldown,
                ByteBufCodecs.VAR_INT, DataPayload::iframes,
                ByteBufCodecs.DOUBLE, DataPayload::pushScale,
                DataPayload::new);

        public static DataPayload of(DodgeData.Values v) {
            return new DataPayload(v.cooldown(), v.iframes(), v.pushScale());
        }

        @Override
        public Type<DataPayload> type() {
            return TYPE;
        }
    }

    /** The server accepted the owner's dodge; {@code cooldownTicks} is the scaled cooldown it stamped. */
    public record AcceptPayload(int cooldownTicks) implements CustomPacketPayload {
        public static final Type<AcceptPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "dodge_accept"));
        public static final StreamCodec<ByteBuf, AcceptPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, AcceptPayload::cooldownTicks, AcceptPayload::new);

        @Override
        public Type<AcceptPayload> type() {
            return TYPE;
        }
    }

    /** The client's handler of {@link DataPayload}: this client's copy takes the numbers; nonsense leaves it on what it had. */
    public static void apply(DataPayload payload) {
        try {
            DodgeData.setClient(new DodgeData.Values(payload.cooldown(), payload.iframes(), payload.pushScale()));
        } catch (IllegalArgumentException e) {
            // a server that sends nonsense leaves this client on what it had
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        private Registration() {
        }

        @SubscribeEvent
        public static void register(RegisterPayloadHandlersEvent event) {
            var registrar = event.registrar("1");
            registrar.playToClient(DataPayload.TYPE, DataPayload.STREAM_CODEC, (payload, context) -> apply(payload));
            registrar.playToClient(AcceptPayload.TYPE, AcceptPayload.STREAM_CODEC,
                    (payload, context) -> DodgeData.accepted(payload.cooldownTicks()));
        }
    }

    @EventBusSubscriber(modid = CastleLib.MODID)
    public static final class Events {
        private Events() {
        }

        /** Login and {@code /reload}: the numbers go to every player who receives the data. */
        @SubscribeEvent
        public static void onDatapackSync(OnDatapackSyncEvent event) {
            DataPayload p = DataPayload.of(DodgeData.server());
            event.getRelevantPlayers().forEach(player -> PacketDistributor.sendToPlayer(player, p));
        }
    }
}
