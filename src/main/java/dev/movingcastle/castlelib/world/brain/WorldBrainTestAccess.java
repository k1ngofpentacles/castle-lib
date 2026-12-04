package dev.movingcastle.castlelib.world.brain;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/**
 * The one surface the pack tests reach by reflection (they compile against a Castle Lib jar that may lack this package):
 * public static methods with plain types only. Not for other mods.
 */
public final class WorldBrainTestAccess {
    private WorldBrainTestAccess() {
    }

    /** Turns the brain on or off for one level on a GameTest server (cleared when the level unloads). */
    public static void enableFor(ServerLevel level, boolean on) {
        WorldBrain.setTestOn(level, on);
    }

    /** Whether the brain works on this level now. */
    public static boolean isActive(ServerLevel level) {
        return WorldBrain.active(level);
    }

    /** -1 follow the config file, 0 force the switch off, 1 force it on. */
    public static void setSwitch(int value) {
        WorldBrain.setConfigOverride(value);
    }

    public static boolean onGameTestServer() {
        return WorldBrain.onGameTestServer();
    }

    public static int indexedCount(ServerLevel level) {
        return BrainIndex.count(level);
    }

    public static boolean isIndexed(ServerLevel level, int entityId) {
        return BrainIndex.contains(level, entityId);
    }

    /** Sorted entity ids indexed in the chunk with this packed long. */
    public static int[] indexedIn(ServerLevel level, long chunk) {
        return BrainIndex.idsIn(level, chunk);
    }

    public static long crossings() {
        return BrainIndex.crossings();
    }

    public static void setTiming(boolean on) {
        BrainIndex.setTiming(on);
    }

    /** The mode the loaded data gives an entity type id: {@code none}, {@code directed} or {@code observed}. */
    public static String modeOf(String entityTypeId) {
        return BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(entityTypeId))
                .map(t -> WorldBrainTables.modeOf(t).getSerializedName()).orElse("none");
    }

    public static int brainGoalPriorityOf(String entityTypeId) {
        return BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(entityTypeId))
                .flatMap(WorldBrainTables::entryFor).flatMap(ModeEntry::brainGoalPriority).orElse(-1);
    }

    /**
     * Resolves a type against two made-up entries (first and second), to test "id beats tag, then priority, then file id".
     * Entries are given as type reference lists ({@code "minecraft:cow"} or {@code "#minecraft:undead"}), a mode name and a priority.
     * Returns the winning mode name, or {@code none}.
     */
    public static String resolveDemo(String entityTypeId, String[] types1, String mode1, int priority1, String[] types2,
            String mode2, int priority2) {
        var type = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(entityTypeId));
        List<WorldBrainTables.Ranked> list = new ArrayList<>();
        list.add(demo("castlelib:demo_a", types1, mode1, priority1));
        list.add(demo("castlelib:demo_b", types2, mode2, priority2));
        return WorldBrainTables.resolve(type, WorldBrainTables.sorted(list)).map(e -> e.mode().getSerializedName()).orElse("none");
    }

    private static WorldBrainTables.Ranked demo(String id, String[] types, String mode, int priority) {
        List<ModeEntry.TypeRef> refs = new ArrayList<>();
        for (String s : types) {
            boolean tag = s.startsWith("#");
            refs.add(new ModeEntry.TypeRef(tag, ResourceLocation.parse(tag ? s.substring(1) : s)));
        }
        BrainMode m = BrainMode.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, new com.google.gson.JsonPrimitive(mode))
                .getOrThrow(IllegalArgumentException::new);
        return new WorldBrainTables.Ranked(ResourceLocation.parse(id), new ModeEntry(1, refs, m, priority,
                java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty(),
                java.util.Optional.empty()));
    }

    // ---- orders (part 1b) ----

    /** kind: 0 FLEE_FROM, 1 GO_TO, 2 STAY_NEAR. Returns whether the mob accepted. {@code amount} is the distance or radius. */
    public static boolean give(Mob mob, int kind, double x, double y, double z, double amount, double speed, int delay, int expiry) {
        net.minecraft.world.phys.Vec3 p = new net.minecraft.world.phys.Vec3(x, y, z);
        Order o = switch (kind) {
            case 0 -> Order.fleeFrom(p, amount, null, speed, delay, expiry);
            case 1 -> Order.goTo(p, speed, delay, expiry);
            default -> Order.stayNear(p, amount, speed, delay, expiry);
        };
        return BrainOrders.give(mob, o);
    }

    public static void cancel(Mob mob) {
        BrainOrders.cancel(mob);
    }

    public static boolean hasOrder(Mob mob) {
        return BrainOrders.current(mob) != null;
    }

    /** Number of BrainGoal instances on the mob's goal selector. */
    public static int brainGoalCount(Mob mob) {
        int n = 0;
        for (var g : mob.goalSelector.getAvailableGoals()) {
            if (g.getGoal() instanceof BrainGoal) {
                n++;
            }
        }
        return n;
    }

    /** Whether the mob's brain goal is running now. */
    public static boolean brainGoalRunning(Mob mob) {
        return mob.goalSelector.getAvailableGoals().stream().anyMatch(g -> g.getGoal() instanceof BrainGoal && g.isRunning());
    }

    /** Simple class names of the goals running now, in selector order. */
    public static String runningGoals(Mob mob) {
        StringBuilder sb = new StringBuilder();
        for (var g : mob.goalSelector.getAvailableGoals()) {
            if (g.isRunning()) {
                sb.append(g.getGoal().getClass().getSimpleName()).append('@').append(g.getPriority()).append(' ');
            }
        }
        return sb.toString().trim();
    }

    /** The game tick the mob's first path request of its current or last order started, or -1. */
    public static long firstPathTick(Mob mob) {
        return BrainOrders.firstRequestTickOf(mob);
    }

    /** Every goal of the mob with priority and running flag (diagnostics). */
    public static String allGoals(Mob mob) {
        StringBuilder sb = new StringBuilder();
        for (var g : mob.goalSelector.getAvailableGoals()) {
            sb.append(g.getGoal().getClass().getSimpleName()).append('@').append(g.getPriority()).append(g.isRunning() ? "*" : "").append(' ');
        }
        return sb + "held=" + BrainOrders.heldCount() + " goal=" + (BrainOrders.goalOf(mob) != null) + " removed=" + mob.getRemovalReason() + " health=" + mob.getHealth() + " tick=" + mob.tickCount + " gt=" + mob.level().getGameTime()
                + " hurtBy=" + mob.getLastHurtByMob();
    }

    public static int maxPathStartsPerTick() {
        return BrainOrders.maxStartsPerTick();
    }

    public static void resetOrderStats() {
        BrainOrders.resetStats();
    }

    public static String[] trace(Mob mob) {
        return BrainOrders.trace(mob).toArray(new String[0]);
    }

    /** Queues {@code count} items that each busy-wait {@code micros} microseconds; events queue or everyday queue. */
    public static void submitBurn(boolean events, int count, int micros) {
        for (int i = 0; i < count; i++) {
            BrainClock.submit(events ? WorkClass.EVENT_CAST : WorkClass.NEAR_PULSE, () -> {
                long end = System.nanoTime() + micros * 1000L;
                while (System.nanoTime() < end) {
                    Thread.onSpinWait();
                }
                BURN_DONE.incrementAndGet();
                return true;
            });
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger BURN_DONE = new java.util.concurrent.atomic.AtomicInteger();

    public static int burnDone() {
        return BURN_DONE.get();
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger> CLASS_BURN_DONE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Queues {@code count} busy-wait items of {@code micros} microseconds on one named work class (part 1h clock test). */
    public static void submitBurnClass(String classId, int count, int micros) {
        WorkClass target = null;
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                target = c;
            }
        }
        if (target == null) {
            throw new IllegalArgumentException("unknown work class " + classId);
        }
        java.util.concurrent.atomic.AtomicInteger done = CLASS_BURN_DONE.computeIfAbsent(classId, k -> new java.util.concurrent.atomic.AtomicInteger());
        for (int i = 0; i < count; i++) {
            BrainClock.submit(target, () -> {
                long end = System.nanoTime() + micros * 1000L;
                while (System.nanoTime() < end) {
                    Thread.onSpinWait();
                }
                done.incrementAndGet();
                return true;
            });
        }
    }

    public static int burnDoneClass(String classId) {
        var d = CLASS_BURN_DONE.get(classId);
        return d == null ? 0 : d.get();
    }

    /** Drops all queued clock work and the done counters (part 1h clock test). */
    public static void clockClear() {
        BrainClock.clear();
        CLASS_BURN_DONE.clear();
    }

    /** The allowance's last working tick: server tick, spent ns, box ns, items run, longest item ns. */
    public static long[] clockLastTick(boolean events) {
        var t = BrainClock.lastTick(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY);
        return new long[] {t.serverTick(), t.spent(), t.budget(), t.items(), t.longestItem()};
    }

    /** Which allowance a work class is bound to now, as a boolean: true for events. */
    public static boolean classIsEvents(String classId) {
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                return c.allowance() == BrainClock.Allowance.EVENTS;
            }
        }
        throw new IllegalArgumentException("unknown work class " + classId);
    }

    public static int clockPending(boolean events) {
        return BrainClock.pending(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY);
    }

    public static boolean clockListening() {
        return BrainClock.listening();
    }

    /** Worst nanoseconds one allowance spent in a single tick since the last reset. */
    public static long clockMaxNanos(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).maxNanos();
    }

    public static long clockMeanNanos(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).meanNanos();
    }

    /** p99 nanoseconds per working tick of one allowance since the last reset (part 1e bench; a read of BrainClock's own ring). */
    public static long clockP99Nanos(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).p99Nanos();
    }

    /** Longest single item per work class since the last reset, as {@code id=nanos} lines (part 1e bench). */
    public static String[] clockMaxItemNanos() {
        List<String> out = new ArrayList<>();
        for (WorkClass c : WorkClass.values()) {
            out.add(c.id() + "=" + BrainClock.maxItemNanos(c));
        }
        return out.toArray(new String[0]);
    }

    // ---- part 1f: stage timing, casts, goal removal, crossing split ----

    public static void setStageTiming(boolean on) {
        BrainClock.setStageTiming(on);
    }

    /** One stage's cost as {@code count, mean, p99, max} (nanoseconds). Stages: CAST_COLLECT, CAST_CHECK, CAST_FINISH, ACT_MEMBER, ACT_PREP, PATH_REQUEST. */
    public static long[] stageUse(String stage) {
        BrainClock.StageUse u = BrainClock.stageUse(BrainClock.Stage.valueOf(stage));
        return new long[] {u.count(), u.meanNanos(), u.p99Nanos(), u.maxNanos()};
    }

    /** Casts the runner accepted since the last reset (a trigger that passed the guards); the cast itself is queued work. */
    public static long castsQueued() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.castsQueued();
    }

    /** Goals taken off mobs whose order ended since the server started. */
    public static long goalsRemoved() {
        return BrainOrders.goalsRemoved();
    }

    /** Work waiting in one class queue, by class id (for example {@code near_pulse}). */
    public static int clockPendingClass(String classId) {
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                return BrainClock.pending(c);
            }
        }
        return -1;
    }

    /** Work due now in one class queue, by class id (not counting due-time items still waiting). */
    public static int clockReadyClass(String classId) {
        for (WorkClass c : WorkClass.values()) {
            if (c.id().equals(classId)) {
                return BrainClock.ready(c);
            }
        }
        return -1;
    }

    /** Mean nanoseconds of chunk-set creation and removal per timed crossing, or -1. */
    public static long meanLifecycleNanos() {
        return BrainIndex.meanLifecycleNanosPerCrossing();
    }

    public static long lifecycleOps() {
        return BrainIndex.lifecycleOps();
    }

    /** Ticks on which one allowance worked since the last reset (part 1e bench). */
    public static long clockWorkTicks(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).ticks();
    }

    /** Mean nanoseconds per timed index crossing since {@link #setTiming(boolean)} last turned on, or -1 (part 1e bench). */
    public static long meanCrossingNanos() {
        return BrainIndex.meanCrossingNanos();
    }

    public static void resetClockStats() {
        BrainClock.resetStats();
        BURN_DONE.set(0);
    }

    // ---- events and the herd flight (part 1c) ----

    /** Clears running events, region and herd cooldowns, and the started counters. */
    public static void resetEvents() {
        dev.movingcastle.castlelib.world.brain.event.EventRunner.reset();
    }

    /** Herd flights started since the last reset. */
    public static int herdFlightsStarted() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.started(dev.movingcastle.castlelib.world.brain.event.HerdFlightKind.ID);
    }

    public static int eventsRunning() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.runningCount();
    }

    public static String lastRefusal() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.lastRefusal();
    }

    public static long samplerWakes() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.wakes();
    }

    public static long samplerGathers() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.gathers();
    }

    public static long samplerSampled() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.sampled();
    }

    public static boolean samplerListening() {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.listening();
    }

    /** Items one allowance has run since the last reset. */
    public static long clockItems(boolean events) {
        return BrainClock.use(events ? BrainClock.Allowance.EVENTS : BrainClock.Allowance.EVERYDAY).items();
    }

    /** The dry run of an event instance (file id, for example {@code castlelib:herd_flight}) at a position: the lines it prints. */
    public static String[] dryRun(ServerLevel level, String eventId, double x, double y, double z) {
        var named = dev.movingcastle.castlelib.world.brain.event.EventTables.get(ResourceLocation.parse(eventId));
        if (named == null) {
            return new String[] {"no event instance " + eventId};
        }
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.dryRun(level, named, new net.minecraft.world.phys.Vec3(x, y, z))
                .toArray(new String[0]);
    }

    public static boolean isKept(Mob mob) {
        return KeptAnimals.isKept(mob);
    }

    /**
     * Builds a group of {@code heads} animals with no live members and calls every public method of the group, the ledger item
     * and the kinds registry on it. Returns a one-line summary; any exception reaches the caller.
     */
    public static String groupSmoke(String entityTypeId, int x, int y, int z, int heads) {
        var type = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(entityTypeId));
        GroupRecord g = GroupRecord.bodiless(type, new BlockPos(x, y, z), heads);
        GroupRecord moved = g.withAnchor(new BlockPos(x + 1, y, z)).withHeadCount(heads + 1);
        GroupRecord with = g.withMember(7);
        GroupRecord back = with.withoutMember(7);
        GroupRecord none = g.withMembers(java.util.Set.of());
        LedgerItem item = g.toLedgerItem();
        boolean known = LedgerKinds.isKnown(item.kind());
        return "bodiless=" + g.isBodiless() + " live=" + g.liveCount() + " bodilessHeads=" + g.bodilessHeads()
                + " effective=" + g.effectiveHeads() + " member7=" + g.hasMember(7) + " movedHeads=" + moved.headCount()
                + " withLive=" + with.liveCount() + " backBodiless=" + back.isBodiless() + " noneBodiless=" + none.isBodiless()
                + " kind=" + item.kind() + " known=" + known + " key=" + item.key() + " stateHeads=" + item.state().getInt("heads")
                + " text=" + g.describe();
    }

    // ---- part 1r: reservations ----

    /** The id of the newest group a flight issued, or 0. */
    public static long lastGroupId() {
        GroupRecord g = dev.movingcastle.castlelib.world.brain.event.EventRunner.lastGroup();
        return g == null ? 0L : g.id();
    }

    /** The state code of the newest flight group, or -1. */
    public static int lastGroupStateCode() {
        GroupRecord g = dev.movingcastle.castlelib.world.brain.event.EventRunner.lastGroup();
        return g == null ? -1 : g.state().code();
    }

    /** How many members of the newest flight group have a UUID beside their id, and how many members it has. */
    public static int[] lastGroupUuids() {
        GroupRecord g = dev.movingcastle.castlelib.world.brain.event.EventRunner.lastGroup();
        return g == null ? new int[] {-1, -1} : new int[] {g.memberUuids().size(), g.liveCount()};
    }

    /** The ledger key and the ledger id of the newest flight group (the key is the id in hex). */
    public static String lastGroupKey() {
        GroupRecord g = dev.movingcastle.castlelib.world.brain.event.EventRunner.lastGroup();
        return g == null ? "" : g.toLedgerItem().key();
    }

    /** The level's next group id, issued now (moves the saved counter). */
    public static long issueGroupId(ServerLevel level) {
        return WorldBrainSaved.of(level).nextGroupId();
    }

    /**
     * Writes a fresh saved-data object after {@code issued} ids, reads it back and returns
     * {@code {version written, version read, next id before saving, next id after reading, dirty after reading}}.
     */
    public static long[] savedRoundTrip(ServerLevel level, int issued) {
        WorldBrainSaved s = new WorldBrainSaved();
        for (int i = 0; i < issued; i++) {
            s.nextGroupId();
        }
        net.minecraft.nbt.CompoundTag tag = s.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess());
        WorldBrainSaved back = WorldBrainSaved.load(tag, level.registryAccess());
        return new long[] {tag.getInt("version"), back.version(), s.peekNext(), back.peekNext(), back.isDirty() ? 1 : 0};
    }

    /** Whether a fresh level data object is marked dirty before any id is issued (it must not be). */
    public static boolean freshSavedIsDirty() {
        return new WorldBrainSaved().isDirty();
    }

    /** The fixed state codes as {@code NAME=code} lines. */
    public static String[] stateCodes() {
        List<String> out = new ArrayList<>();
        for (GroupState s : GroupState.values()) {
            out.add(s.name() + "=" + s.code());
        }
        return out.toArray(new String[0]);
    }

    /** The work class bindings as {@code id=allowance} lines, from the table. */
    public static String[] workClassBindings() {
        List<String> out = new ArrayList<>();
        for (WorkClass c : WorkClass.values()) {
            out.add(c.id() + "=" + c.allowance().name().toLowerCase(java.util.Locale.ROOT));
        }
        return out.toArray(new String[0]);
    }

    public static void markBrainAdded(java.util.UUID uuid) {
        BrainIndex.markBrainAdded(uuid);
    }

    public static boolean isMarkedBrainAdded(java.util.UUID uuid) {
        return BrainIndex.isMarkedBrainAdded(uuid);
    }

    public static long markedJoins() {
        return BrainIndex.markedJoins();
    }

    public static long loadedFromDiskJoins() {
        return BrainIndex.loadedFromDiskJoins();
    }

    /** Indexes an id with no entity behind it (as a cancelled join leaves it). */
    public static void injectStale(ServerLevel level, int id, long chunk) {
        BrainIndex.injectForTest(level, id, chunk, BrainMode.DIRECTED);
    }

    public static long staleDropped() {
        return BrainIndex.staleDropped();
    }

    public static long payloadsSent() {
        return BrainPayloads.sent();
    }

    public static String payloadPrefix() {
        return BrainPayloads.PREFIX;
    }

    public static void addHerdEntry(ServerLevel level, long groupId, long chunk) {
        BrainIndex.addHerd(level, new BrainIndex.HerdEntry(groupId, chunk, java.util.OptionalInt.empty()));
    }

    public static void removeHerdEntry(ServerLevel level, long groupId) {
        BrainIndex.removeHerd(level, groupId);
    }

    public static long[] herdsIn(ServerLevel level, long chunk) {
        return BrainIndex.herdsIn(level, chunk);
    }

    public static int herdEntryCount(ServerLevel level) {
        return BrainIndex.herdEntryCount(level);
    }

    /** Whether the member stamp attachment is declared, and whether this entity carries one (it never should in phase 1). */
    public static boolean stampDeclared() {
        return BrainStamp.HERD_STAMP.get() != null;
    }

    public static boolean hasStamp(net.minecraft.world.entity.Entity entity) {
        return entity.hasData(BrainStamp.HERD_STAMP);
    }

    /** The alarm range in blocks the herd sampler uses for this mob: gait 0 walking, 1 sprinting, 2 sneaking. -1 when the herd event is off. */
    public static double alarmRange(Mob mob, int gait) {
        return dev.movingcastle.castlelib.world.brain.event.HerdSampler.alarmRange(mob.getType(), gait);
    }

    /** The names of the mode entry's record components (a far field there would be a mistake: point 11). */
    public static String[] modeEntryFields() {
        List<String> out = new ArrayList<>();
        for (java.lang.reflect.RecordComponent c : ModeEntry.class.getRecordComponents()) {
            out.add(c.getName());
        }
        return out.toArray(new String[0]);
    }

    public static int chunkEventsQueued() {
        return ChunkEvents.size();
    }

    // ---- carcasses and scavengers (part 1d) ----

    /** A signal length in ticks for carcasses made from now on; -1 gives the data's. Cleared by {@link #resetEvents()}. */
    public static void setCarcassSignal(int ticks) {
        dev.movingcastle.castlelib.world.brain.event.Carcasses.setSignalOverride(ticks);
    }

    public static int carcassCount(ServerLevel level) {
        return dev.movingcastle.castlelib.world.brain.event.Carcasses.count(level);
    }

    public static long carcassesMade() {
        return dev.movingcastle.castlelib.world.brain.event.Carcasses.made();
    }

    /** Makes a carcass directly (no death, no event) from the vanilla instance's numbers; false when the instance is off. */
    public static boolean addCarcass(ServerLevel level, double x, double y, double z) {
        var named = dev.movingcastle.castlelib.world.brain.event.EventTables.firstEnabled(dev.movingcastle.castlelib.world.brain.event.ScavengerGatheringKind.ID);
        return named != null && dev.movingcastle.castlelib.world.brain.event.Carcasses.make(level, named.entry(),
                new net.minecraft.world.phys.Vec3(x, y, z), 1.0, null) != null;
    }

    /** One line per carcass in the chunk: ledger kind, key, mass, signal now, gathered, x y z. */
    public static String[] carcassesIn(ServerLevel level, long chunk) {
        List<String> out = new ArrayList<>();
        for (var c : dev.movingcastle.castlelib.world.brain.event.Carcasses.inChunk(level, chunk)) {
            var item = c.toLedgerItem(level.getGameTime());
            out.add(item.kind() + " " + item.key() + " " + c.mass + " " + c.signal(level.getGameTime()) + " " + c.gathered()
                    + " " + c.pos.x + " " + c.pos.y + " " + c.pos.z);
        }
        return out.toArray(new String[0]);
    }

    /** Drops the carcasses in a chunk as an unloading chunk would; how many went. */
    public static int dropCarcassChunk(ServerLevel level, long chunk) {
        return dev.movingcastle.castlelib.world.brain.event.Carcasses.dropChunk(level, chunk);
    }

    /** Items waiting (due or not) in the event upkeep class. */
    public static int upkeepPending() {
        return BrainClock.pending(WorkClass.EVENT_UPKEEP);
    }

    public static int scavengerGatheringsStarted() {
        return dev.movingcastle.castlelib.world.brain.event.EventRunner.started(dev.movingcastle.castlelib.world.brain.event.ScavengerGatheringKind.ID);
    }

    /** The ledger kinds known (the carcass kind is among them). */
    public static boolean carcassKindKnown() {
        return LedgerKinds.isKnown(LedgerKinds.CARCASS);
    }

    /** Current order kind of the mob ("GO_TO", "STAY_NEAR"...), or "none". */
    public static String orderKind(Mob mob) {
        Order o = BrainOrders.current(mob);
        return o == null ? "none" : o.kind().name();
    }
}
