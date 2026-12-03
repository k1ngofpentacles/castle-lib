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
        return c == null ? null : new EventCause(c.pos, -1, "dry run: carcass " + c.key() + (c.gathered() ? " (already gathered)" : ""));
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
        /** A scavenger that passed the checks, with the sort keys taken once (a sort over many must not read boxes per compare). */
        private record Found(Mob mob, double volume, double distSqr, int id) {
        }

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
            this.moreReason = "more than " + max + " scavengers";
        }

        @Override
        void check(int id) {
            if (!(level.getEntity(id) instanceof Mob m) || m.isRemoved() || !m.getType().is(tag)) {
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
                found.add(new Found(m, Carcasses.volume(m.getBoundingBox()), m.position().distanceToSqr(carcass.pos), id));
            } else {
                noteKeeper.add(id, m.getType(), left);
            }
        }

        @Override
        @Nullable
        EventCast finishStep() {
            found.sort(Comparator.<Found>comparingDouble(f -> -f.volume()).thenComparingDouble(Found::distSqr).thenComparingInt(Found::id));
            List<Integer> members = new ArrayList<>();
            for (Found f : found) {
                if (members.size() < max) {
                    members.add(f.id());
                } else {
                    noteKeeper.add(f.id(), f.mob().getType(), moreReason);
                }
            }
            return new EventCast(List.copyOf(members), null, noteKeeper.texts());
        }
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
        BrainTells.gathering(level, BlockPos.containing(event.cause.pos()));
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
            if (!(level.getEntity(members.get(ev.cursor)) instanceof Mob m) || remaining <= 0) {
                continue;
            }
            int delay = (int) Math.round(Math.min(delayMax, Math.sqrt(m.position().distanceToSqr(c.pos)) * perBlock));
            Order go = Order.goTo(c.pos, speed, delay, remaining)
                    .andThen(Order.stayNear(c.pos, stay, speed, 0, remaining));
            BrainOrders.give(m, go);
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.ACT_MEMBER, System.nanoTime() - m0);
            }
        }
        return ev.cursor >= members.size();
    }
}
