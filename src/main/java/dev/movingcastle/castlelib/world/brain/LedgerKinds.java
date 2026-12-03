package dev.movingcastle.castlelib.world.brain;

import dev.movingcastle.castlelib.CastleLib;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/** The ledger item kinds, registered by id. Later parts add theirs (carcass, hunt mark). */
public final class LedgerKinds {
    /** A herd or flock as a group record. */
    public static final ResourceLocation GROUP = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "group");

    /** A dead animal's scent as scavengers sense it (part 1d): in memory, decays, dropped with its chunk. */
    public static final ResourceLocation CARCASS = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "carcass");

    private static final Set<ResourceLocation> KINDS = Collections.synchronizedSet(new LinkedHashSet<>());

    static {
        KINDS.add(GROUP);
        KINDS.add(CARCASS);
    }

    private LedgerKinds() {
    }

    /** Registers a kind; returns it. Registering twice is harmless. */
    public static ResourceLocation register(ResourceLocation id) {
        KINDS.add(id);
        return id;
    }

    public static boolean isKnown(ResourceLocation id) {
        return KINDS.contains(id);
    }

    public static Set<ResourceLocation> all() {
        synchronized (KINDS) {
            return Set.copyOf(KINDS);
        }
    }
}
