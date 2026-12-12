package dev.movingcastle.castlelib.combat.stagger;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * The clientbound stagger payloads (structural list: {@code castlelib:stagger}, {@code castlelib:hitstun},
 * {@code castlelib:fizzle}).
 */
@EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class StaggerNetwork {
    private StaggerNetwork() {
    }

    /** To a staggered player only (itself), at stagger start: the first game tick it is no longer staggered. */
    public record StaggerPayload(long until) implements CustomPacketPayload {
        public static final Type<StaggerPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "stagger"));
        public static final StreamCodec<ByteBuf, StaggerPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, StaggerPayload::until, StaggerPayload::new);

        @Override
        public Type<StaggerPayload> type() {
            return TYPE;
        }
    }

    /**
     * Sibling of {@link StaggerPayload} (hitstun council), to one player only (itself): {@code stunUntil} is the first game
     * tick it is no longer in hitstun (the client buffers a dodge pressed before it, rule H-3). {@link Long#MIN_VALUE} means "unchanged".
     * (The {@code dodgeReadyAt} field of a perfect dodge is gone: USER 2026-12-11 no perfect dodge.)
     */
    public record HitstunPayload(long stunUntil) implements CustomPacketPayload {
        public static final Type<HitstunPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "hitstun"));
        public static final StreamCodec<ByteBuf, HitstunPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, HitstunPayload::stunUntil,
                HitstunPayload::new);

        @Override
        public Type<HitstunPayload> type() {
            return TYPE;
        }
    }

    /** To the caster and every player tracking it: the cast from {@code hand} fizzled. */
    public record FizzlePayload(int entityId, InteractionHand hand) implements CustomPacketPayload {
        public static final Type<FizzlePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "fizzle"));
        public static final StreamCodec<ByteBuf, FizzlePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, FizzlePayload::entityId,
                ByteBufCodecs.idMapper(i -> InteractionHand.values()[i], InteractionHand::ordinal), FizzlePayload::hand,
                FizzlePayload::new);

        @Override
        public Type<FizzlePayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        // version "2": the HitstunPayload codec changed (dodgeReadyAt removed, USER 2026-12-11 no perfect dodge)
        var registrar = event.registrar("2");
        registrar.playToClient(StaggerPayload.TYPE, StaggerPayload.STREAM_CODEC, (payload, context) -> {
            StaggerGates.setClientStagger(context.player(), payload.until());
            // PROVISIONAL(roll-ends-on-flinch): the stagger takes the tell layer from the roll clip: the owner's roll is over
            dev.movingcastle.castlelib.combat.dodge.RollGate.flinchClient();
        });
        registrar.playToClient(HitstunPayload.TYPE, HitstunPayload.STREAM_CODEC, (payload, context) -> {
            StaggerGates.setClientHitstun(context.player(), payload.stunUntil());
            if (payload.stunUntil() != Long.MIN_VALUE) { // MIN_VALUE = "unchanged": no new flinch
                dev.movingcastle.castlelib.combat.dodge.RollGate.flinchClient();
            }
        });
        registrar.playToClient(FizzlePayload.TYPE, FizzlePayload.STREAM_CODEC,
                (payload, context) -> NeoForge.EVENT_BUS.post(
                        new FizzleClientEvent(context.player().level(), payload.entityId(), payload.hand())));
    }
}
