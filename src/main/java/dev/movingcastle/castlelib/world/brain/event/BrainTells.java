package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.BrainOrders;
import dev.movingcastle.castlelib.world.brain.BrainPayloads;
import dev.movingcastle.castlelib.world.brain.EyeShinePayload;
import dev.movingcastle.castlelib.world.brain.Order;
import dev.movingcastle.castlelib.world.brain.WorkClass;
import dev.movingcastle.castlelib.world.brain.WorldBrain;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * The tells of the events (lq-333 p2c; design: docs/agents/notes/world-brain-p2-tells-design.md). Herd alarm: the alarmed animal's
 * call, its startle (a WATCH order) or, for a hurt one, its bolt of dust, in one event item submitted when the runner accepts the
 * cause. Gathering: the set-out call of the first wolf and fox, a growl at the kill now and then, and the eye-shine messages to
 * the players near. Everything is data ({@code calls} and numbers of the instance) and goes out once per event; the growl and end
 * items and the StartTracking listener live only while a gathering runs. No lambda, method reference or string join runs in a work
 * item (lq-333 p2a7): text for the notes and tests is built when read.
 */
public final class BrainTells {
    /** PROVISIONAL(wb-t4): the height above a threat's feet the startled animal looks at (a player's eyes 1.6, a wolf's 0.7). */
    static final double THREAT_EYE_HEIGHT = 1.0;
    /** PROVISIONAL(wb-t4): the dust puff's size, used when the herd instance has no dust_count. */
    static final int DEFAULT_DUST = 8;

    private BrainTells() {
    }

    private static int alarmMobId = -1;
    private static EventCause.Kind alarmKind;
    private static int alarmCalls;
    private static int alarmSounds;
    private static int watchesGiven;
    private static int bolts;
    private static int gatheringMembers = -1;
    private static int gatheringCalls;
    private static int gatheringEnds;
    private static int setOutCalls;
    private static int atKillCalls;
    private static int eyeOn;
    private static int eyeOff;
    private static int lateOn;
    /** Test overrides: the set-out chance (-1 none) and the growl interval in ticks (0 none). */
    private static double setOutChanceOverride = -1.0;
    private static int growlTicksOverride;

    private static final List<Gathering> ACTIVE = new ArrayList<>();
    private static Tracker tracker;

    // ---- herd alarm ----

    /** Queues the alarmed animal's tell as one event item, at once (the cast takes about 10 to 26 ticks to give its first orders). */
    static void submitAlarm(ServerLevel level, EventEntry entry, EventCause cause) {
        BrainClock.submit(WorkClass.EVENT_UPKEEP, new AlarmItem(level, entry, cause));
    }

    /** The early tell item. */
    static final class AlarmItem implements BrainClock.WorkItem {
        private final ServerLevel level;
        private final EventEntry entry;
        private final EventCause cause;

        AlarmItem(ServerLevel level, EventEntry entry, EventCause cause) {
            this.level = level;
            this.entry = entry;
            this.cause = cause;
        }

        @Override
        public boolean run() {
            if (!WorldBrain.active(level)) {
                return true;
            }
            if (level.getEntity(cause.alarmedId()) instanceof Mob m && !m.isRemoved() && BrainOrders.accepts(m)) {
                alarm(level, m, cause.pos(), cause.kind(), m.getType(), entry);
            }
            return true;
        }
    }

    /**
     * Once per herd event, from the early tell item: the alarmed animal's call (a species with no row is silent), then for a sighted
     * threat its startle, or for a hurt animal its bolt at once. {@code alarmed} is null when gone.
     */
    public static void alarm(ServerLevel level, @Nullable Mob alarmed, Vec3 threat, EventCause.Kind kind, EntityType<?> type, EventEntry entry) {
        alarmMobId = alarmed == null ? -1 : alarmed.getId();
        alarmKind = kind;
        alarmCalls++;
        if (alarmed == null) {
            return;
        }
        EventEntry.Call call = entry.call(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        if (call != null) {
            playCall(level, alarmed, call, entry.num("alarm_range", 36.0));
            alarmSounds++;
        }
        int freeze = (int) entry.num("freeze_ticks", 10.0);
        if (kind == EventCause.Kind.SIGHT && freeze > 0) {
            if (BrainOrders.give(alarmed, Order.watch(threat.add(0.0, THREAT_EYE_HEIGHT, 0.0), freeze))) {
                watchesGiven++;
            }
        } else {
            bolt(level, alarmed, (int) entry.num("dust_count", DEFAULT_DUST));
        }
    }

    /** The end of a startle (from the brain goal): the bolt, with the dust count of the herd instance. */
    public static void bolt(ServerLevel level, Mob mob) {
        EventTables.Named named = EventTables.firstEnabled(HerdFlightKind.ID);
        bolt(level, mob, named == null ? DEFAULT_DUST : (int) named.entry().num("dust_count", DEFAULT_DUST));
    }

    /** The bolt: a puff of the ground block's own particles at the hooves and that block's step sound at pitch 0.8. Once. */
    static void bolt(ServerLevel level, Mob mob, int dust) {
        BlockPos on = mob.getOnPos();
        BlockState ground = level.getBlockState(on);
        double topY = mob.getY() + 0.1;
        double soundY = mob.getY();
        if (ground.isAir()) {
            // p2c3: a hit's knockback lifts the animal; look down at most 3 blocks for the ground
            BlockPos p = mob.blockPosition().below();
            ground = level.getBlockState(p);
            for (int i = 1; i < 3 && ground.isAir(); i++) {
                p = p.below();
                ground = level.getBlockState(p);
            }
            if (ground.isAir()) {
                return;
            }
            topY = p.getY() + 1.0 + 0.1;
            soundY = topY;
        }
        bolts++;
        lastBoltTick = level.getGameTime();
        if (dust > 0) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), mob.getX(), topY, mob.getZ(), dust,
                    0.25, 0.05, 0.25, 0.1);
        }
        level.playSound(null, mob.getX(), soundY, mob.getZ(), ground.getSoundType().getStepSound(), SoundSource.NEUTRAL, 1.0F, 0.8F);
    }

    /** Plays a call from a mob now and its repeats as due-time items; a range of R blocks is play volume R / 16. */
    private static void playCall(ServerLevel level, Mob mob, EventEntry.Call call, double rangeBlocks) {
        float volume = (float) (rangeBlocks / 16.0);
        play(level, mob, call.sound(), volume);
        long tick = level.getServer().getTickCount();
        for (int k = 1; k < call.repeat(); k++) {
            BrainClock.submitAt(WorkClass.EVENT_UPKEEP, tick + (long) k * Math.max(1, call.gapTicks()), new RepeatCall(level, mob, call.sound(), volume));
        }
    }

    private static void play(ServerLevel level, Mob mob, ResourceLocation sound, float volume) {
        SoundEvent event = BuiltInRegistries.SOUND_EVENT.get(sound);
        if (event != null) {
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), event, SoundSource.NEUTRAL, volume, 1.0F);
        }
    }

    /** A repeat of a call (the chicken's three clucks). */
    static final class RepeatCall implements BrainClock.WorkItem {
        private final ServerLevel level;
        private final Mob mob;
        private final ResourceLocation sound;
        private final float volume;

        RepeatCall(ServerLevel level, Mob mob, ResourceLocation sound, float volume) {
            this.level = level;
            this.mob = mob;
            this.sound = sound;
            this.volume = volume;
        }

        @Override
        public boolean run() {
            if (!mob.isRemoved() && WorldBrain.active(level)) {
                play(level, mob, sound, volume);
            }
            return true;
        }
    }

    // ---- scavengers gathering ----

    /** One running gathering's tell: who, where, until when, and its due-time items. */
    static final class Gathering {
        final ServerLevel level;
        final RunningEvent event;
        final Vec3 pos;
        final int[] ids;
        final long until;
        final EventEntry entry;
        final long seed;
        final boolean shine;
        final byte maxLight;
        final Set<UUID> notified = new HashSet<>();
        BrainClock.WorkItem growlItem;
        BrainClock.WorkItem endItem;
        int growls;

        Gathering(ServerLevel level, RunningEvent event, Vec3 pos, int[] ids, long until, EventEntry entry, long seed, boolean shine, byte maxLight) {
            this.level = level;
            this.event = event;
            this.pos = pos;
            this.ids = ids;
            this.until = until;
            this.entry = entry;
            this.seed = seed;
            this.shine = shine;
            this.maxLight = maxLight;
        }
    }

    /**
     * The gathering's tell, from the event's TELL stage: the first member of each species with a {@code set_out} row calls with the
     * chance (one roll per species, seeded from the carcass id), the growl item is scheduled, and the eye-shine goes to the players near.
     * The tell lasts until the carcass signal ends (the end of the members' stay orders), which is later than the event's own end.
     */
    public static void gathering(ServerLevel level, RunningEvent event, Vec3 carcass, List<Integer> memberIds, EventEntry entry) {
        gatheringMembers = memberIds.size();
        gatheringCalls++;
        Carcasses.Carcass c = Carcasses.nearest(level, carcass, 0.5);
        long now = level.getGameTime();
        long until = c == null ? now : now + c.remaining(now);
        long seed = c == null ? 0L : c.id;
        int[] ids = new int[memberIds.size()];
        int n = 0;
        List<EntityType<?>> seen = new ArrayList<>();
        double chance = setOutChanceOverride >= 0.0 ? setOutChanceOverride : entry.num("set_out_call_chance", 0.33);
        double setOutRange = entry.num("set_out_range", 48.0);
        boolean anyAtKill = false;
        for (int i = 0; i < memberIds.size(); i++) {
            if (!(level.getEntity(memberIds.get(i)) instanceof Mob m) || m.isRemoved()) {
                continue;
            }
            ids[n++] = m.getId();
            String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(m.getType()).toString();
            if (entry.call(new StringBuilder("at_kill/").append(typeId).toString()) != null) {
                anyAtKill = true;
            }
            if (seen.contains(m.getType())) {
                continue;
            }
            seen.add(m.getType());
            EventEntry.Call call = entry.call(new StringBuilder("set_out/").append(typeId).toString());
            if (call != null && HerdFlightKind.frac((int) (seed ^ (seed >>> 32)), 10 + seen.size()) < chance) {
                playCall(level, m, call, setOutRange);
                setOutCalls++;
            }
        }
        if (n == 0 || until <= now) {
            return;
        }
        int[] live = java.util.Arrays.copyOf(ids, n);
        double shineRange = entry.num("eye_shine_range", 0.0);
        Gathering g = new Gathering(level, event, carcass, live, until, entry, seed, shineRange > 0.0,
                (byte) Math.max(0, Math.min(15, (int) entry.num("eye_shine_max_light", 7.0)))); // a light level, 0-15
        ACTIVE.add(g);
        long tick = level.getServer().getTickCount();
        if (anyAtKill) {
            g.growlItem = new GrowlItem(g);
            BrainClock.submitAt(WorkClass.EVENT_UPKEEP, tick + growlInterval(g), g.growlItem);
        }
        g.endItem = new EndItem(g);
        BrainClock.submitAt(WorkClass.EVENT_UPKEEP, tick + (until - now), g.endItem);
        if (g.shine) {
            registerTracker();
            EyeShinePayload on = new EyeShinePayload(live, until, true, g.maxLight);
            for (ServerPlayer p : level.players()) {
                if (p.position().distanceToSqr(carcass) <= shineRange * shineRange) {
                    BrainPayloads.send(p, on);
                    g.notified.add(p.getUUID());
                    eyeOn++;
                }
            }
        }
    }

    private static int growlInterval(Gathering g) {
        if (growlTicksOverride > 0) {
            return growlTicksOverride;
        }
        double min = g.entry.num("growl_every_min", 100.0);
        double max = Math.max(min, g.entry.num("growl_every_max", 240.0));
        return (int) Math.max(1.0, Math.round(min + HerdFlightKind.frac((int) (g.seed ^ (g.seed >>> 32)), 100 + g.growls) * (max - min)));
    }

    /** One member within the stay radius + 2 of the carcass growls; the item waits again until the gathering ends. */
    static final class GrowlItem implements BrainClock.WorkItem {
        private final Gathering g;

        GrowlItem(Gathering g) {
            this.g = g;
        }

        @Override
        public boolean run() {
            if (!ACTIVE.contains(g) || g.level.getGameTime() >= g.until || !WorldBrain.active(g.level)) {
                return true;
            }
            double near = g.entry.num("stay_radius", 3.0) + 2.0;
            int n = g.ids.length;
            for (int k = 0; k < n; k++) {
                int id = g.ids[(g.growls + k) % n];
                if (g.level.getEntity(id) instanceof Mob m && !m.isRemoved() && m.position().distanceToSqr(g.pos) <= near * near) {
                    String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(m.getType()).toString();
                    EventEntry.Call call = g.entry.call(new StringBuilder("at_kill/").append(typeId).toString());
                    if (call != null) {
                        playCall(g.level, m, call, g.entry.num("at_kill_range", 16.0));
                        atKillCalls++;
                        break;
                    }
                }
            }
            g.growls++;
            BrainClock.submitAt(WorkClass.EVENT_UPKEEP, g.level.getServer().getTickCount() + growlInterval(g), this);
            return true;
        }
    }

    /** The due-time end of a gathering's tell: the carcass signal is spent. */
    static final class EndItem implements BrainClock.WorkItem {
        private final Gathering g;

        EndItem(Gathering g) {
            this.g = g;
        }

        @Override
        public boolean run() {
            end(g, true, true);
            return true;
        }
    }

    /**
     * The event ended (its act is done, or it was cancelled). The tell goes on until the signal ends (its own end item), unless the
     * brain is off or the signal is already spent.
     */
    public static void gatheringEnd(ServerLevel level, RunningEvent event) {
        gatheringEnds++;
        for (int i = ACTIVE.size() - 1; i >= 0; i--) {
            Gathering g = ACTIVE.get(i);
            if (g.event == event && (!WorldBrain.active(level) || level.getGameTime() >= g.until)) {
                end(g, true, false);
            }
        }
    }

    /** Ends a gathering's tell: cancels its items, sends "off" to the players told, and takes the tracking listener off with the last. */
    private static void end(Gathering g, boolean sendOff, boolean fromEndItem) {
        if (!ACTIVE.remove(g)) {
            return;
        }
        if (g.growlItem != null) {
            BrainClock.cancel(WorkClass.EVENT_UPKEEP, g.growlItem);
        }
        if (g.endItem != null && !fromEndItem) {
            BrainClock.cancel(WorkClass.EVENT_UPKEEP, g.endItem);
        }
        if (g.shine && sendOff) {
            EyeShinePayload off = new EyeShinePayload(g.ids, 0L, false, g.maxLight);
            for (ServerPlayer p : g.level.players()) {
                if (g.notified.contains(p.getUUID())) {
                    BrainPayloads.send(p, off);
                    eyeOff++;
                }
            }
        }
        boolean anyShine = false;
        for (Gathering o : ACTIVE) {
            anyShine |= o.shine;
        }
        if (!anyShine) {
            unregisterTracker();
        }
    }

    /** A level goes away: its gatherings end silently. */
    static void dropLevel(ServerLevel level) {
        for (int i = ACTIVE.size() - 1; i >= 0; i--) {
            if (ACTIVE.get(i).level == level) {
                end(ACTIVE.get(i), false, false);
            }
        }
    }

    // ---- late trackers ----

    /** The StartTracking listener, on the bus only while a gathering with eye-shine runs. */
    public static final class Tracker {
        @SubscribeEvent
        public void onStartTracking(PlayerEvent.StartTracking event) {
            if (!(event.getEntity() instanceof ServerPlayer p)) {
                return;
            }
            int id = event.getTarget().getId();
            for (int i = 0, size = ACTIVE.size(); i < size; i++) {
                Gathering g = ACTIVE.get(i);
                if (!g.shine || g.level != p.level() || g.level.getGameTime() >= g.until || g.notified.contains(p.getUUID())) {
                    continue;
                }
                for (int member : g.ids) {
                    if (member == id) {
                        BrainPayloads.send(p, new EyeShinePayload(new int[] {id}, g.until, true, g.maxLight));
                        lateOn++;
                        break;
                    }
                }
            }
        }
    }

    private static void registerTracker() {
        if (tracker == null) {
            tracker = new Tracker();
            NeoForge.EVENT_BUS.register(tracker);
        }
    }

    private static void unregisterTracker() {
        if (tracker != null) {
            NeoForge.EVENT_BUS.unregister(tracker);
            tracker = null;
        }
    }

    /** Server start: the bus registration path is linked once here, outside every budget (registers and unregisters at once). */
    public static void warm() {
        registerTracker();
        unregisterTracker();
    }

    // ---- test seams ----

    static void resetForTest() {
        alarmMobId = -1;
        alarmKind = null;
        alarmCalls = 0;
        alarmSounds = 0;
        watchesGiven = 0;
        bolts = 0;
        lastBoltTick = -1;
        actHoldTicks = 0;
        gatheringMembers = -1;
        gatheringCalls = 0;
        gatheringEnds = 0;
        setOutCalls = 0;
        atKillCalls = 0;
        eyeOn = 0;
        eyeOff = 0;
        lateOn = 0;
        setOutChanceOverride = -1.0;
        growlTicksOverride = 0;
        for (int i = ACTIVE.size() - 1; i >= 0; i--) {
            end(ACTIVE.get(i), false, false);
        }
        unregisterTracker();
    }

    public static void forceSetOutChance(double chance) {
        setOutChanceOverride = chance;
    }

    public static void forceGrowlTicks(int ticks) {
        growlTicksOverride = ticks;
    }

    public static int lastAlarmMobId() {
        return alarmMobId;
    }

    public static String lastAlarmKind() {
        return alarmKind == null ? "" : alarmKind.name();
    }

    public static int alarmCalls() {
        return alarmCalls;
    }

    public static int alarmSounds() {
        return alarmSounds;
    }

    public static int watchesGiven() {
        return watchesGiven;
    }

    public static int bolts() {
        return bolts;
    }

    private static long lastBoltTick = -1;
    private static int actHoldTicks;

    public static long lastBoltTick() {
        return lastBoltTick;
    }

    /** Test seam: the herd's act waits this many ticks after the cause (0 = off), like a cold first event. */
    public static void forceActHold(int ticks) {
        actHoldTicks = ticks;
    }

    static boolean actHeld(RunningEvent ev, long now) {
        return actHoldTicks > 0 && now < ev.causeTick + actHoldTicks;
    }

    public static int lastGatheringMembers() {
        return gatheringMembers;
    }

    public static int gatheringCalls() {
        return gatheringCalls;
    }

    public static int gatheringEnds() {
        return gatheringEnds;
    }

    public static int setOutCalls() {
        return setOutCalls;
    }

    public static int atKillCalls() {
        return atKillCalls;
    }

    public static int eyeOn() {
        return eyeOn;
    }

    public static int eyeOff() {
        return eyeOff;
    }

    public static int lateOn() {
        return lateOn;
    }

    public static int activeGatherings() {
        return ACTIVE.size();
    }

    public static boolean trackerOn() {
        return tracker != null;
    }
}
