package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.BrainOrders;
import dev.movingcastle.castlelib.world.brain.KeptAnimals;
import dev.movingcastle.castlelib.world.brain.Order;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Event 2, scavengers at a kill ({@code castlelib:scavenger_gathering}). The cause is a carcass (made by {@link Carcasses}). The
 * cast is the members of the role tag {@code scavenger} (vanilla: fox, wolf) in the index's chunk lists within the sense distance,
 * directed and unkept (a tamed wolf is kept), awake, in entity-ticking chunks: at most four, larger bodies first, ties by
 * distance. The act gives each a GO_TO(carcass) with a start delay that grows with distance, chained to STAY_NEAR(carcass, 3) for
 * as long as the signal lasts. Nothing is eaten, dropped or moved. All numbers are in the instance file
 * ({@code events/scavenger_gathering.json}); PROVISIONAL(wb-13..16) as noted there.
 */
public final class ScavengerGatheringKind implements EventKind {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "scavenger_gathering");
    private static final int NOTE_LIMIT = 12;
    /** PROVISIONAL(wb-15): sense distance in blocks. */
    static final double SENSE_DISTANCE = 48.0;
    /** PROVISIONAL(wb-16): scavengers per carcass. */
    static final int MAX_SCAVENGERS = 4;

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Nullable
    @Override
    public EventCause causeAt(ServerLevel level, EventEntry entry, Vec3 pos) {
        Carcasses.Carcass c = Carcasses.nearest(level, pos, 4.0);
        return c == null ? null : new EventCause(c.pos, -1, "dry run: carcass " + c.key() + (c.gathered() ? " (already gathered)" : ""), EventCause.Kind.DRY_RUN);
    }

    @Override
    public CastJob beginCast(ServerLevel level, EventEntry entry, EventCause cause) {
        List<String> notes = new ArrayList<>();
        Carcasses.Carcass carcass = Carcasses.nearest(level, cause.pos(), 0.5);
        if (carcass == null) {
            notes.add("the carcass is gone");
            return new ScavengerCast(level, entry, null, new EventCast(List.of(), null, notes));
        }
        if (carcass.gathered()) {
            notes.add("this carcass already had its gathering");
            return new ScavengerCast(level, entry, null, new EventCast(List.of(), null, notes));
        }
        long now = level.getGameTime();
        if (carcass.remaining(now) <= 0) {
            notes.add("the carcass has no signal left");
            return new ScavengerCast(level, entry, null, new EventCast(List.of(), null, notes));
        }
        if (entry.roleTag("scavenger") == null) {
            notes.add("the instance names no scavenger role");
            return new ScavengerCast(level, entry, null, new EventCast(List.of(), null, notes));
        }
        return new ScavengerCast(level, entry, carcass, null);
    }

    /** The scavenger cast in slices; the finish sorts by id first so notes and ties come out as in one pass. */
    private static final class ScavengerCast extends StagedCast {
        private final Carcasses.Carcass carcass;
        private final TagKey<EntityType<?>> tag;
        private final double sense;
        private final int max;
        private final List<Found> found = new ArrayList<>();
        private final NoteKeeper noteKeeper = new NoteKeeper(NOTE_LIMIT);
        private final String moreReason;

        ScavengerCast(ServerLevel level, EventEntry entry, @Nullable Carcasses.Carcass carcass, @Nullable EventCast early) {
            super(level, carcass == null ? 0 : ChunkPos.getX(ChunkPos.asLong(BlockPos.containing(carcass.pos))),
                    carcass == null ? 0 : ChunkPos.getZ(ChunkPos.asLong(BlockPos.containing(carcass.pos))),
                    (int) Math.ceil(entry.num("sense_distance", SENSE_DISTANCE) / 16.0), early);
            this.carcass = carcass;
            this.tag = entry.roleTag("scavenger");
            this.sense = entry.num("sense_distance", SENSE_DISTANCE);
            this.max = (int) entry.num("max_scavengers", MAX_SCAVENGERS);
            // lq-333 p2a7: no string join (an invokedynamic site) inside a work item
            this.moreReason = new StringBuilder("more than ").append(max).append(" scavengers").toString();
        }

        @Override
        void check(int id) {
            net.minecraft.world.entity.Entity ent = level.getEntity(id);
            if (ent == null || ent.isRemoved()) {
                // lq-311 p2a3: the collect no longer purges; the stale id is dropped from the index here
                dev.movingcastle.castlelib.world.brain.BrainIndex.dropStale(level, id);
                return;
            }
            if (!(ent instanceof Mob m) || !m.getType().is(tag)) {
                return;
            }
            String left = null;
            if (m.position().distanceToSqr(carcass.pos) > sense * sense) {
                left = "beyond the sense distance";
            } else if (!BrainOrders.accepts(m)) {
                left = KeptAnimals.isKept(m) ? "kept animal" : "not directed";
            } else if (m.isSleeping()) {
                // the fox overrides isSleeping with its own sleeping flag, so this covers both
                left = "asleep";
            } else if (!level.isPositionEntityTicking(m.blockPosition())) {
                left = "not in an entity-ticking chunk";
            }
            if (left == null) {
                found.add(new Found(m.getType(), Carcasses.volume(m.getBoundingBox()), m.position().distanceToSqr(carcass.pos), id));
            } else {
                noteKeeper.add(id, m.getType(), left);
            }
        }

        @Override
        @Nullable
        EventCast finishStep() {
            long s0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
            Found[] top = select(found, max, noteKeeper, moreReason);
            BrainClock.recordSub(BrainClock.Stage.SFIN_SELECT, s0);
            s0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
            List<Integer> members = new ArrayList<>(top.length);
            for (Found f : top) {
                members.add(f.id());
            }
            BrainClock.recordSub(BrainClock.Stage.SFIN_MEMBERS, s0);
            s0 = BrainClock.stageTiming() ? BrainClock.stageClock() : 0L;
            EventCast made = new EventCast(List.copyOf(members), null, noteKeeper);
            BrainClock.recordSub(BrainClock.Stage.SFIN_CAST, s0);
            return made;
        }
    }

    /** A scavenger that passed the checks, with the sort keys taken once (a compare must not read boxes). */
    record Found(EntityType<?> type, double volume, double distSqr, int id) {
    }

    /** Larger bodies first, then nearer, then smaller id (lq-333 p2a7: a named class, no lambda in the finish). */
    static final class BySize implements Comparator<Found> {
        @Override
        public int compare(Found a, Found b) {
            int c = Double.compare(-a.volume(), -b.volume());
            if (c == 0) {
                c = Double.compare(a.distSqr(), b.distSqr());
            }
            return c != 0 ? c : Integer.compare(a.id(), b.id());
        }
    }

    /**
     * lq-311 p2a9: the first {@code max} of the candidates in {@link BySize} order, found in one pass with a small sorted window
     * (the old finish sorted every candidate and kept {@code max}). Every other candidate is noted with {@code moreReason}; the
     * note keeper keeps the smallest ids whatever the order they come in, so the notes are those the full sort gave.
     */
    static Found[] select(List<Found> all, int max, NoteKeeper keeper, String moreReason) {
        BySize order = new BySize();
        Found[] top = new Found[Math.max(0, Math.min(max, all.size()))];
        int n = 0;
        for (int i = 0, size = all.size(); i < size; i++) {
            Found f = all.get(i);
            Found out = f;
            if (n < top.length) {
                out = null;
                n++;
            } else if (top.length == 0 || order.compare(f, top[n - 1]) >= 0) {
                keeper.add(f.id(), f.type(), moreReason);
                continue;
            } else {
                out = top[n - 1];
            }
            int at = n - 1;
            while (at > 0 && order.compare(f, top[at - 1]) < 0) {
                top[at] = top[at - 1];
                at--;
            }
            top[at] = f;
            if (out != null) {
                keeper.add(out.id(), out.type(), moreReason);
            }
        }
        return top;
    }

    /**
     * lq-311 p2a9, test only: {@code n} synthetic candidates (a few body sizes so ties happen, ids shuffled) picked by the old finish
     * (sort all, take {@code max}) and by {@link #select}; returns {@code newMembers, oldMembers, newNotes, oldNotes, newNanos, oldNanos}.
     */
    public static String[] selfCheck(int n, int max, long seed, int noteLimit) {
        java.util.Random rnd = new java.util.Random(seed);
        List<Found> all = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            all.add(new Found(rnd.nextBoolean() ? EntityType.FOX : EntityType.WOLF, 0.2 + 0.1 * rnd.nextInt(3), rnd.nextInt(6) * 4.0, 1000 + rnd.nextInt(100000) * n + i));
        }
        String more = "more than " + max + " scavengers";
        NoteKeeper oldKeeper = new NoteKeeper(noteLimit);
        long t0 = System.nanoTime();
        List<Found> sorted = new ArrayList<>(all);
        sorted.sort(new BySize());
        List<Integer> oldMembers = new ArrayList<>();
        for (Found f : sorted) {
            if (oldMembers.size() < max) {
                oldMembers.add(f.id());
            } else {
                oldKeeper.add(f.id(), f.type(), more);
            }
        }
        long oldNanos = System.nanoTime() - t0;
        NoteKeeper newKeeper = new NoteKeeper(noteLimit);
        t0 = System.nanoTime();
        Found[] top = select(all, max, newKeeper, more);
        long newNanos = System.nanoTime() - t0;
        List<Integer> newMembers = new ArrayList<>();
        for (Found f : top) {
            newMembers.add(f.id());
        }
        return new String[] {newMembers.toString(), oldMembers.toString(), newKeeper.texts().toString(), oldKeeper.texts().toString(),
                String.valueOf(newNanos), String.valueOf(oldNanos)};
    }

    @Override
    public void onStart(ServerLevel level, EventEntry entry, RunningEvent event) {
        Carcasses.Carcass c = Carcasses.nearest(level, event.cause.pos(), 0.5);
        if (c != null) {
            c.gathered = true;
        }
    }

    @Override
    public void tell(ServerLevel level, EventEntry entry, RunningEvent event) {
        BrainTells.gathering(level, event, event.cause.pos(), event.cast.members(), entry);
    }

    @Override
    public void onEnd(ServerLevel level, EventEntry entry, RunningEvent event) {
        BrainTells.gatheringEnd(level, event);
    }

    @Override
    public int windowTicks(EventEntry entry) {
        return (int) entry.num("window_ticks", 2.0);
    }

    @Override
    public boolean act(ServerLevel level, EventEntry entry, RunningEvent ev) {
        Carcasses.Carcass c = Carcasses.nearest(level, ev.cause.pos(), 0.5);
        if (c == null) {
            return true;
        }
        int remaining = c.remaining(level.getGameTime());
        double perBlock = entry.num("delay_per_block", 1.0);
        double delayMax = entry.num("delay_max", 60.0);
        double speed = entry.num("speed", 1.0);
        double stay = entry.num("stay_radius", 3.0);
        List<Integer> members = ev.cast.members();
        boolean timed = BrainClock.stageTiming();
        int end = Math.min(members.size(), ev.cursor + HerdFlightKind.ACT_SLICE);
        for (; ev.cursor < end; ev.cursor++) {
            long m0 = timed ? System.nanoTime() : 0L;
            long k1 = timed ? BrainClock.stageClock() : 0L;
            if (!(level.getEntity(members.get(ev.cursor)) instanceof Mob m) || remaining <= 0) {
                continue;
            }
            // lq-333 p2a7 (PROVISIONAL(wb-5)): the designed delay counts from the cause
            int delay = ev.delayFromCause((int) Math.round(Math.min(delayMax, Math.sqrt(m.position().distanceToSqr(c.pos)) * perBlock)),
                    level.getGameTime());
            Order go = Order.goTo(c.pos, speed, delay, remaining)
                    .andThen(Order.stayNear(c.pos, stay, speed, 0, remaining));
            BrainOrders.give(m, go);
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.ACT_MEMBER, System.nanoTime() - m0, k1);
            }
        }
        return ev.cursor >= members.size();
    }
}
