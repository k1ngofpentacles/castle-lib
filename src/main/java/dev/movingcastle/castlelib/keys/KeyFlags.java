package dev.movingcastle.castlelib.keys;

import com.mojang.serialization.Codec;
import dev.movingcastle.castlelib.CastleLib;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * The one owner-synced attachment that carries server-only state to the client for key rules (K1): a set of flag ids.
 * Common code. No tick handler: a flag changes only when a server system calls {@link #setFlag}.
 */
public final class KeyFlags {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, CastleLib.MODID);

    private static final Codec<Set<ResourceLocation>> CODEC = ResourceLocation.CODEC.listOf()
            .xmap(list -> (Set<ResourceLocation>) new HashSet<>(list), set -> List.copyOf(set));

    /**
     * {@code castlelib:key_flags}, saved, synced to the owning player only (never to trackers), copied through death
     * (a flag is state of the player, such as "has the bracelet charged"; the system that owns the flag clears it when
     * it should not survive death).
     */
    public static final Supplier<AttachmentType<Set<ResourceLocation>>> FLAGS = ATTACHMENTS.register("key_flags",
            () -> AttachmentType.<Set<ResourceLocation>>builder(() -> Set.of())
                    .serialize(CODEC)
                    .copyOnDeath()
                    .sync((holder, to) -> holder == to,
                            ByteBufCodecs.<RegistryFriendlyByteBuf, ResourceLocation, Set<ResourceLocation>>collection(
                                    HashSet::new, ResourceLocation.STREAM_CODEC))
                    .build());

    /** Times {@link #setFlag} wrote the attachment (each write is one sync). Tests read it. */
    private static volatile int writes;

    private KeyFlags() {
    }

    public static void init(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }

    /** Sets or clears a flag. Writes (and so syncs) only when the set actually changes; returns whether it changed. */
    public static boolean setFlag(ServerPlayer player, ResourceLocation id, boolean on) {
        Set<ResourceLocation> current = player.hasData(FLAGS) ? player.getData(FLAGS) : Set.of();
        if (current.contains(id) == on) {
            return false;
        }
        Set<ResourceLocation> next = new HashSet<>(current);
        if (on) {
            next.add(id);
        } else {
            next.remove(id);
        }
        writes++;
        player.setData(FLAGS, next);
        return true;
    }

    /** Whether the flag is set, on either side (the client reads the synced copy). Does not create the attachment. */
    public static boolean has(Player player, ResourceLocation id) {
        return player.hasData(FLAGS) && player.getData(FLAGS).contains(id);
    }

    public static int writes() {
        return writes;
    }
}
