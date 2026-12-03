package dev.movingcastle.castlelib.world.brain;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;

/**
 * A herd or flock as a group record ("room for herds without bodies"): entity type, anchor position, head count, and an
 * <em>optional</em> set of live member ids. A group may have heads and no live members (its animals are records only); every
 * method works then, and every user of a group must accept that shape. No saving, no sync, no behaviour.
 *
 * <p>Fields with fixed meanings (far-fauna council, point 4), reserved now and set by later phases except where noted:
 * {@code id} (64 bit, from {@link WorldBrainSaved}; 0 means not yet issued, as in a dry run), {@code memberUuids} (the live
 * members by UUID beside their int ids), {@code youngCount}, {@code weak} (a member id, optional), {@code heading} (degrees),
 * {@code state} (phase 1 sets {@link GroupState#FLEEING} during herd flight and nothing else), {@code epoch}, {@code revision}
 * (counts changes: the sender's dirty flag), {@code seed} and {@code spread} (for the member layout), the centre as three
 * doubles, {@code dueTime} (a game tick) and {@code stamp} (a game tick).
 *
 * @param headCount how many animals the group stands for (zero or more)
 * @param liveMembers ids of members that currently have bodies; may be empty even when {@code headCount > 0}
 */
public record GroupRecord(long id, EntityType<?> type, BlockPos anchor, int headCount, Set<Integer> liveMembers,
        Map<Integer, UUID> memberUuids, int youngCount, OptionalInt weak, float heading, GroupState state, int epoch,
        int revision, long seed, float spread, double centreX, double centreY, double centreZ, long dueTime, long stamp) {
    public GroupRecord {
        if (type == null || anchor == null) {
            throw new IllegalArgumentException("a group needs a type and an anchor");
        }
        if (headCount < 0) {
            throw new IllegalArgumentException("head count below zero");
        }
        anchor = anchor.immutable();
        liveMembers = liveMembers == null ? Set.of() : Set.copyOf(liveMembers);
        memberUuids = memberUuids == null ? Map.of() : Map.copyOf(memberUuids);
        weak = weak == null ? OptionalInt.empty() : weak;
        state = state == null ? GroupState.GRAZING : state;
    }

    /** A new record with the given id; the centre is the anchor's centre, the state grazing, every other field zero. */
    public static GroupRecord create(long id, EntityType<?> type, BlockPos anchor, int headCount, Set<Integer> liveMembers) {
        return new GroupRecord(id, type, anchor, headCount, liveMembers, Map.of(), 0, OptionalInt.empty(), 0.0F, GroupState.GRAZING,
                0, 0, 0L, 0.0F, anchor.getX() + 0.5, anchor.getY(), anchor.getZ() + 0.5, 0L, 0L);
    }

    /** As {@link #create(long, EntityType, BlockPos, int, Set)} with the live members' UUIDs beside their ids. */
    public static GroupRecord create(long id, EntityType<?> type, BlockPos anchor, int headCount, Set<Integer> liveMembers,
            Map<Integer, UUID> uuids) {
        GroupRecord base = create(id, type, anchor, headCount, liveMembers);
        return new GroupRecord(base.id, base.type, base.anchor, base.headCount, base.liveMembers, uuids, 0, OptionalInt.empty(), 0.0F,
                GroupState.GRAZING, 0, 0, 0L, 0.0F, base.centreX, base.centreY, base.centreZ, 0L, 0L);
    }

    /** A group with heads and no live members and no issued id. */
    public static GroupRecord bodiless(EntityType<?> type, BlockPos anchor, int headCount) {
        return create(0L, type, anchor, headCount, Set.of());
    }

    /** The ledger key of an id: its hex. */
    public static String keyOf(long id) {
        return Long.toHexString(id);
    }

    /** True when no member currently has a body. */
    public boolean isBodiless() {
        return liveMembers.isEmpty();
    }

    public int liveCount() {
        return liveMembers.size();
    }

    /** Heads without bodies (never negative). */
    public int bodilessHeads() {
        return Math.max(0, headCount - liveMembers.size());
    }

    /** The heads the group stands for: the head count, or the live members when there are more of them. */
    public int effectiveHeads() {
        return Math.max(headCount, liveMembers.size());
    }

    public boolean hasMember(int entityId) {
        return liveMembers.contains(entityId);
    }

    /** A mutable copy for the withers; building it bumps the revision once. */
    private static final class B {
        long id;
        EntityType<?> type;
        BlockPos anchor;
        int headCount;
        Set<Integer> live;
        Map<Integer, UUID> uuids;
        int young;
        OptionalInt weak;
        float heading;
        GroupState state;
        int epoch;
        int revision;
        long seed;
        float spread;
        double cx;
        double cy;
        double cz;
        long due;
        long stamp;

        GroupRecord build() {
            return new GroupRecord(id, type, anchor, headCount, live, uuids, young, weak, heading, state, epoch, revision + 1, seed, spread,
                    cx, cy, cz, due, stamp);
        }
    }

    private B copy() {
        B b = new B();
        b.id = id;
        b.type = type;
        b.anchor = anchor;
        b.headCount = headCount;
        b.live = liveMembers;
        b.uuids = memberUuids;
        b.young = youngCount;
        b.weak = weak;
        b.heading = heading;
        b.state = state;
        b.epoch = epoch;
        b.revision = revision;
        b.seed = seed;
        b.spread = spread;
        b.cx = centreX;
        b.cy = centreY;
        b.cz = centreZ;
        b.due = dueTime;
        b.stamp = stamp;
        return b;
    }

    public GroupRecord withId(long newId) {
        B b = copy();
        b.id = newId;
        return b.build();
    }

    public GroupRecord withHeadCount(int heads) {
        B b = copy();
        b.headCount = heads;
        return b.build();
    }

    public GroupRecord withAnchor(BlockPos pos) {
        B b = copy();
        b.anchor = pos;
        return b.build();
    }

    public GroupRecord withMembers(Set<Integer> ids) {
        B b = copy();
        b.live = ids == null ? Set.of() : ids;
        Map<Integer, UUID> kept = new HashMap<>(memberUuids);
        kept.keySet().retainAll(b.live);
        b.uuids = kept;
        return b.build();
    }

    public GroupRecord withMember(int entityId) {
        HashSet<Integer> next = new HashSet<>(liveMembers);
        next.add(entityId);
        return withMembers(next);
    }

    /** Adds a live member with its UUID. */
    public GroupRecord withMember(int entityId, UUID uuid) {
        HashSet<Integer> next = new HashSet<>(liveMembers);
        next.add(entityId);
        B b = copy();
        b.live = next;
        Map<Integer, UUID> map = new HashMap<>(memberUuids);
        map.put(entityId, uuid);
        b.uuids = map;
        return b.build();
    }

    public GroupRecord withoutMember(int entityId) {
        HashSet<Integer> next = new HashSet<>(liveMembers);
        next.remove(entityId);
        return withMembers(next);
    }

    public GroupRecord withState(GroupState next) {
        B b = copy();
        b.state = next;
        return b.build();
    }

    public GroupRecord withHeading(float degrees) {
        B b = copy();
        b.heading = degrees;
        return b.build();
    }

    public GroupRecord withCentre(double x, double y, double z) {
        B b = copy();
        b.cx = x;
        b.cy = y;
        b.cz = z;
        return b.build();
    }

    /** The ledger shape of this group. The live ids are not part of the state (they are runtime). Its key is the id's hex. */
    public LedgerItem toLedgerItem() {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        tag.putLong("anchor", anchor.asLong());
        tag.putInt("heads", headCount);
        tag.putLong("id", id);
        tag.putInt("young", youngCount);
        tag.putFloat("heading", heading);
        tag.putByte("state", state.code());
        tag.putInt("epoch", epoch);
        tag.putInt("revision", revision);
        tag.putLong("seed", seed);
        tag.putFloat("spread", spread);
        tag.putDouble("cx", centreX);
        tag.putDouble("cy", centreY);
        tag.putDouble("cz", centreZ);
        tag.putLong("due", dueTime);
        tag.putLong("stamp", stamp);
        weak.ifPresent(w -> tag.putInt("weak", w));
        String key = id != 0L ? keyOf(id) : BuiltInRegistries.ENTITY_TYPE.getKey(type) + "@" + anchor.getX() + "," + anchor.getY() + ","
                + anchor.getZ();
        return new LedgerItem(LedgerKinds.GROUP, key, tag);
    }

    public String describe() {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type) + " x" + headCount + " at " + anchor.toShortString() + " (" + liveMembers.size()
                + " live)" + (id != 0L ? " id " + keyOf(id) : " id unissued") + " " + state.name().toLowerCase(java.util.Locale.ROOT);
    }
}
