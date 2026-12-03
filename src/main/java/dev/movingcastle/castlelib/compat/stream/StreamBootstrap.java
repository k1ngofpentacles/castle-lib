package dev.movingcastle.castlelib.compat.stream;

import net.neoforged.neoforge.common.NeoForge;

/** Registers the stream's listeners from Castle Lib's constructor (no {@code @EventBusSubscriber}). */
public final class StreamBootstrap {
    private StreamBootstrap() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(StreamTiers::onAddListeners);
        StreamChop.register();
        dev.movingcastle.castlelib.compat.stream.tend.StreamTend.register();
    }
}
