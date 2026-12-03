package dev.movingcastle.castlelib.keys;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server-side face of Castle Lib's key gates: set a flag a {@link KeyRule#flag} rule reads. Common code. The client half
 * ({@code CastleKeys.register}, {@code registerMenu}, {@code isAvailable}) is {@code keys.client.CastleKeys}, in its own
 * class so this one never names a client type.
 */
public final class CastleKeys {
    private CastleKeys() {
    }

    /** Sets or clears a server flag; syncs to the owner only when the set changes. Returns whether it changed. */
    public static boolean setFlag(ServerPlayer player, ResourceLocation id, boolean on) {
        return KeyFlags.setFlag(player, id, on);
    }
}
