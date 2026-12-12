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
 * PROVISIONAL(dodge-roll-v1) (part 5b): the two clientbound payloads of the dodge. {@link DataPayload} carries {@link DodgeData}'s four numbers at login and
 * on {@code /reload} (the same moment as the animation tables); {@link AcceptPayload} goes to the owner when the server accepts its dodge, with the
 * cooldown the server stamped (physiology scaled), so the client's cooldown equals the server's. A refusal still sends nothing.
 */
public final class DodgeSync {
    private DodgeSync() {
    }

    /** The data file's numbers. */
    public record DataPayload(int cooldown, int iframes, int iframesDelay, double pushScale, int backIframes, int backIframesDelay) implements CustomPacketPayload {
        public static final Type<DataPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "dodge_data"));
        public static final StreamCodec<ByteBuf, DataPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, DataPayload::cooldown,
                ByteBufCodecs.VAR_INT, DataPayload::iframes,
                ByteBufCodecs.VAR_INT, DataPayload::iframesDelay,
                ByteBufCodecs.DOUBLE, DataPayload::pushScale,
                ByteBufCodecs.VAR_INT, DataPayload::backIframes,
                ByteBufCodecs.VAR_INT, DataPayload::backIframesDelay,
                DataPayload::new);

        /** The four global numbers; the backward dodge takes the same window (tests). */
        public DataPayload(int cooldown, int iframes, int iframesDelay, double pushScale) {
            this(cooldown, iframes, iframesDelay, pushScale, iframes, iframesDelay);
        }

        public static DataPayload of(DodgeData.Values v) {
            return new DataPayload(v.cooldown(), v.iframes(), v.iframesDelay(), v.pushScale(), v.backIframes(), v.backIframesDelay());
        }

        @Override
        public Type<DataPayload> type() {
            return TYPE;
        }
    }

    /**
     * The server accepted the owner's dodge; {@code cooldownTicks} is the scaled cooldown it stamped, {@code rollUntil} the game tick the roll holds the player
     * until (the server's accept tick + the roll clip's recovery marker, see {@link RollGate}) so the client asks the same question.
     */
    public record AcceptPayload(int cooldownTicks, long rollUntil) implements CustomPacketPayload {
        public static final Type<AcceptPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "dodge_accept"));
        public static final StreamCodec<ByteBuf, AcceptPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, AcceptPayload::cooldownTicks,
                ByteBufCodecs.VAR_LONG, AcceptPayload::rollUntil,
                AcceptPayload::new);

        @Override
        public Type<AcceptPayload> type() {
            return TYPE;
        }
    }

    /** The client's handler of {@link DataPayload}: this client's copy takes the numbers; nonsense leaves it on what it had. */
    public static void apply(DataPayload payload) {
        try {
            DodgeData.setClient(new DodgeData.Values(payload.cooldown(), payload.iframes(), payload.iframesDelay(), payload.pushScale(), payload.backIframes(), payload.backIframesDelay()));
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
            // version "2": DataPayload gained iframesDelay, AcceptPayload gained rollUntil (0.9.6.4); version "3": DataPayload gained the backward dodge's window (backIframes, backIframesDelay; 0.9.7.2)
            var registrar = event.registrar("3");
            registrar.playToClient(DataPayload.TYPE, DataPayload.STREAM_CODEC, (payload, context) -> apply(payload));
            registrar.playToClient(AcceptPayload.TYPE, AcceptPayload.STREAM_CODEC,
                    (payload, context) -> DodgeData.accepted(payload.cooldownTicks(), payload.rollUntil()));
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
