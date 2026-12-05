package dev.movingcastle.castlelib.combat.window;

import dev.movingcastle.castlelib.CastleLib;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * lq-406e part 3 (USER {@code docs/showcase/decisions.md:844-845}): what everyone nearby gets of a perfect block. Server side
 * ({@link #announce}, called from {@code AnimSignalWiring.onPerfectBlock}): the sound {@link #SOUND} played at the blocker for everyone in
 * earshot (layered on the shield's own block sound, which vanilla plays and this does not touch), and the {@link Payload} to the blocker
 * and every player tracking it, carrying the direction the blow came from. Client side: the payload posts {@link ClientEvent} on the game
 * bus (common class, no client types); {@code client.combat.PerfectBlockCue} draws the sparks. PROVISIONAL(perfect-block-sparks): the sound.
 */
@EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class PerfectBlockFx {
    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, CastleLib.MODID);
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND = SOUNDS.register("combat.perfect_block",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "combat.perfect_block")));
    /** PROVISIONAL(perfect-block-sparks). */
    public static final float SOUND_VOLUME = 1.0F, SOUND_PITCH = 1.0F;

    private PerfectBlockFx() {
    }

    public static void init(IEventBus modBus) {
        SOUNDS.register(modBus);
    }

    /** To the blocker and the players tracking it: {@code (dx, dy, dz)} is the unit direction from the blocker toward the blow, or zero when unknown. */
    public record Payload(int entityId, float dx, float dy, float dz) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "perfect_block"));
        public static final StreamCodec<ByteBuf, Payload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Payload::entityId,
                ByteBufCodecs.FLOAT, Payload::dx,
                ByteBufCodecs.FLOAT, Payload::dy,
                ByteBufCodecs.FLOAT, Payload::dz,
                Payload::new);

        @Override
        public Type<Payload> type() {
            return TYPE;
        }
    }

    /** Posted on the game bus on the CLIENT when the payload arrives. */
    public static final class ClientEvent extends Event {
        private final net.minecraft.world.level.Level level;
        private final Payload payload;

        public ClientEvent(net.minecraft.world.level.Level level, Payload payload) {
            this.level = level;
            this.payload = payload;
        }

        public net.minecraft.world.level.Level level() {
            return level;
        }

        public Payload payload() {
            return payload;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC,
                (payload, context) -> NeoForge.EVENT_BUS.post(new ClientEvent(context.player().level(), payload)));
    }

    /** The unit direction from {@code defender}'s middle toward the blow ({@code source}'s position, else {@code attacker}'s), or null. */
    public static Vec3 blowDirection(LivingEntity defender, LivingEntity attacker, DamageSource source) {
        Vec3 from = source != null ? source.getSourcePosition() : null;
        if (from == null && attacker != null) from = attacker.getBoundingBox().getCenter();
        if (from == null) return null;
        Vec3 d = from.subtract(defender.getBoundingBox().getCenter());
        return d.lengthSqr() < 1e-6 ? null : d.normalize();
    }

    /** Server side, once per perfect block. */
    public static void announce(LivingEntity defender, LivingEntity attacker, DamageSource source) {
        if (defender.level().isClientSide()) return;
        defender.level().playSound(null, defender.getX(), defender.getY(0.6), defender.getZ(), SOUND.get(), defender.getSoundSource(),
                SOUND_VOLUME, SOUND_PITCH);
        Vec3 d = blowDirection(defender, attacker, source);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(defender, d == null ? new Payload(defender.getId(), 0F, 0F, 0F)
                : new Payload(defender.getId(), (float) d.x, (float) d.y, (float) d.z));
    }
}
