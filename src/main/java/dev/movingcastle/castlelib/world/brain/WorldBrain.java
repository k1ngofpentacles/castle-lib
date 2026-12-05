package dev.movingcastle.castlelib.world.brain;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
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
        WorldBrainSounds.init(modBus);
        modBus.addListener(EyeShinePayload::register);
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
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, WorldBrain::onServerStarted);
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, WorldBrain::onLevelLoad);
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("castlelib/worldbrain");
    private static final String EV = "dev.movingcastle.castlelib.world.brain.event.";
    private static final String BR = "dev.movingcastle.castlelib.world.brain.";

    /**
     * lq-333 p2a6: the classes an event touches (the event path of a herd flight, as the class-load log of a test run shows them, not
     * the lambdas), loaded and initialised once at server start, outside every tick budget. The first event of a fresh server used to
     * pay for them inside its work items (2.2, 14 and 4.8 ms), and the whole-server cap of 2 ms per second then held all brain work for
     * 20 ticks each time. Loads classes only: no cast runs, no entity or level is touched, nothing is queued, nothing runs per tick.
     */
    private static final String[] WARM_CLASSES = {
            EV + "EventCause", EV + "EventCause$Kind", EV + "EventRunner$RegionKey", EV + "EventRunner$Pending", EV + "EventRunner$CastStage", EV + "EventRunner$BeginStage",
            EV + "EventRunner$Stage", EV + "EventRunner$1", EV + "EventRunner$Refusal", EV + "EventRunner$Refusal$Code", EV + "StagedCast",
            EV + "HerdFlightKind$HerdCast", EV + "NoteKeeper", EV + "EventCast", EV + "RunningEvent", EV + "RunningEvent$Stage",
            EV + "EventKind$CastJob", EV + "EventTables$Named", EV + "BrainTells", EV + "Carcasses", EV + "ScavengerGatheringKind",
            BR + "GroupRecord", BR + "GroupRecord$B", BR + "GroupState", BR + "WorldBrainSaved", BR + "KeptAnimals", BR + "Order", BR + "Order$Kind",
            BR + "BrainOrders$Held", BR + "BrainOrders$TraceEntry", BR + "BrainGoal", BR + "BrainGoal$1", BR + "BrainClock$Queue", BR + "BrainClock$Track",
            BR + "BrainClock$Delayed", BR + "BrainClock$Stage", BR + "BrainClock$Use", BR + "BrainClock$LastTick", BR + "BrainClock$Stats", BR + "BrainClock$StageUse",
            // lq-333 p2a7: the named classes that replaced lambdas and method references on the event path
            BR + "WorldBrainSaved$Make", BR + "WorldBrainSaved$Load", BR + "BrainOrders$Removal", BR + "BrainOrders$Expiry",
            EV + "ScavengerGatheringKind$ScavengerCast", EV + "ScavengerGatheringKind$ScavengerCast$BySize", EV + "ScavengerGatheringKind$ScavengerCast$Found",
            // lq-333 p2c: the tell classes
            EV + "BrainTells$AlarmItem", EV + "BrainTells$RepeatCall", EV + "BrainTells$Gathering", EV + "BrainTells$GrowlItem",
            // PROVISIONAL(ga): group awareness (the blast cast, its plan and sorters, the target hold)
            EV + "GroupAwarenessKind", EV + "GroupAwarenessKind$GaCast", EV + "GroupAwarenessKind$Plan", EV + "GroupAwarenessKind$Cand",
            EV + "GroupAwarenessKind$InTag", EV + "GroupAwarenessKind$ByCell", EV + "GroupAwarenessKind$ByDistance",
            BR + "GroupTargetHold", BR + "GroupTargetHold$Removal",
            EV + "BrainTells$EndItem", EV + "BrainTells$Tracker", EV + "EventEntry$Call", BR + "EyeShinePayload",
            "it.unimi.dsi.fastutil.ints.IntOpenHashSet","it.unimi.dsi.fastutil.ints.IntOpenHashSet$SetIterator", "it.unimi.dsi.fastutil.ints.IntIterators",
            "it.unimi.dsi.fastutil.ints.IntIterators$EmptyIterator", "it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap",
            "it.unimi.dsi.fastutil.objects.ObjectOpenHashSet", "it.unimi.dsi.fastutil.objects.ObjectOpenHashSet$1",
            "it.unimi.dsi.fastutil.floats.FloatArraySet", "it.unimi.dsi.fastutil.floats.FloatArrays", "java.lang.FdLibm$Atan2", "java.lang.FdLibm$Atan",
    };

    /** Loads {@link #WARM_CLASSES} once when the server has started; logs the milliseconds once at info. */
    private static void onServerStarted(ServerStartedEvent event) {
        long t0 = System.nanoTime();
        ClassLoader loader = WorldBrain.class.getClassLoader();
        int loaded = 0;
        for (String name : WARM_CLASSES) {
            try {
                Class.forName(name, true, loader);
                loaded++;
            } catch (ClassNotFoundException | LinkageError e) {
                // a class an older or newer build lacks: not an error
            }
        }
        dev.movingcastle.castlelib.world.brain.event.BrainTells.warm();
        long t1 = System.nanoTime();
        // lq-333 p2a7: the saved data's first use (a file read when there is one) and its factory, once per level, outside every budget;
        // it marks nothing dirty and writes nothing
        int levels = 0;
        if (switchOn()) {
            for (ServerLevel level : event.getServer().getAllLevels()) {
                WorldBrainSaved.warm(level);
                levels++;
            }
        }
        started = true;
        LOG.info("World brain: event path warmed, {} of {} classes in {} ms, saved data of {} levels in {} ms", loaded, WARM_CLASSES.length,
                (t1 - t0) / 1_000_000L, levels, (System.nanoTime() - t1) / 1_000_000L);
    }

    private static boolean started;

    /** A level loaded after the server started (a dimension made later): its saved data is made now, not in the first event. */
    private static void onLevelLoad(LevelEvent.Load event) {
        if (started && switchOn() && event.getLevel() instanceof ServerLevel level) {
            WorldBrainSaved.warm(level);
        }
    }

    /** Clears every static map, so cooldowns, counters, held goals and markers never carry into the next world (step triage). */
    private static void onServerStopped(ServerStoppedEvent event) {
        started = false;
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
