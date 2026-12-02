package dev.movingcastle.castlelib.physiology;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;

/** Server, game bus: the post-surge crash (design §3.2 rule 6) started or ended. Informational. */
public abstract class CrashEvent extends Event {
    private final ServerPlayer player;

    protected CrashEvent(ServerPlayer player) {
        this.player = player;
    }

    public ServerPlayer getPlayer() {
        return player;
    }

    /** The crash landed; it lasts until {@link #getUntil()} (server tick). */
    public static class Start extends CrashEvent {
        private final long until;

        public Start(ServerPlayer player, long until) {
            super(player);
            this.until = until;
        }

        public long getUntil() {
            return until;
        }
    }

    /** The crash ended. */
    public static class End extends CrashEvent {
        public End(ServerPlayer player) {
            super(player);
        }
    }
}
