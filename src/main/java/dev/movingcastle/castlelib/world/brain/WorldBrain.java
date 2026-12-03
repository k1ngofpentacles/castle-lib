package dev.movingcastle.castlelib.world.brain;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.gametest.GameTestHooks;

/**
 * Entry and guards of the world brain (design: docs/design/world-brain-phase1.md). The brain works on a level only when the
 * server config switch is on, the dimension table enables that dimension, and, on a GameTest server, a test turned it on for
 * that level. Listeners registered here, all on the game bus (event listeners are listed in the part notes).
 */
public final class WorldBrain {
    /** -1 follow the config, 0 force off, 1 force on. Tests only ({@link WorldBrainTestAccess}). */
    private static volatile int configOverride = -1;
    private static final Set<ServerLevel> TEST_ON = ConcurrentHashMap.newKeySet();
    private static Boolean gameTestServer;

    private WorldBrain() {
    }

    /** Called once from the mod constructor: config, tables and listeners. Nothing runs per tick. */
    public static void init(net.neoforged.bus.api.IEventBus modBus, ModContainer container) {
        BrainStamp.init(modBus);
        WorkClass.init();
        container.registerConfig(ModConfig.Type.SERVER, WorldBrainConfig.SPEC, WorldBrainConfig.FILE);
        WorldBrainTables.init();
        BrainIndex.init();
        BrainOrders.init();
        dev.movingcastle.castlelib.world.brain.event.EventTables.init();
        dev.movingcastle.castlelib.world.brain.event.EventRunner.init();
        BrainCommands.init();
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, WorldBrain::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, WorldBrain::onServerStopped);
    }

    /** Clears every static map, so cooldowns, counters, held goals and markers never carry into the next world (step triage). */
    private static void onServerStopped(ServerStoppedEvent event) {
        TEST_ON.clear();
        BrainIndex.clearAll();
        BrainOrders.clearAll();
        dev.movingcastle.castlelib.world.brain.event.EventRunner.reset();
    }

    /** The config switch (with the test override). */
    public static boolean switchOn() {
        int o = configOverride;
        return o >= 0 ? o == 1 : WorldBrainConfig.enabled();
    }

    /** True on a GameTest server (the property is fixed at launch, read once). */
    public static boolean onGameTestServer() {
        Boolean b = gameTestServer;
        if (b == null) {
            b = GameTestHooks.isGametestServer();
            gameTestServer = b;
        }
        return b;
    }

    /** Whether the brain works on this level now: switch, GameTest guard, dimension table. */
    public static boolean active(ServerLevel level) {
        if (!switchOn()) {
            return false;
        }
        if (onGameTestServer() && !TEST_ON.contains(level)) {
            return false;
        }
        return WorldBrainTables.dimensionEnabled(level.dimension().location());
    }

    static void setTestOn(ServerLevel level, boolean on) {
        if (on) {
            TEST_ON.add(level);
        } else {
            TEST_ON.remove(level);
        }
    }

    static void setConfigOverride(int value) {
        configOverride = value;
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            TEST_ON.remove(level);
            BrainIndex.drop(level);
            dev.movingcastle.castlelib.world.brain.event.EventRunner.drop(level);
        }
    }
}
