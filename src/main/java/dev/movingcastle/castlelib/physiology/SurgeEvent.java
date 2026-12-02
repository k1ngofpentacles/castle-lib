package dev.movingcastle.castlelib.physiology;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;

/** Server, game bus: adrenaline surged by {@code amount} (before the cap at 1). Informational (Horizons' Ledger listens). */
public class SurgeEvent extends Event {
    private final ServerPlayer player;
    private final double amount;

    public SurgeEvent(ServerPlayer player, double amount) {
        this.player = player;
        this.amount = amount;
    }

    public ServerPlayer getPlayer() {
        return player;
    }

    public double getAmount() {
        return amount;
    }
}
