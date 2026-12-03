package dev.movingcastle.castlelib.world.brain;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The world brain's only saved data (name {@code castlelib_world_brain}, per level): a {@code version} and the group id counter.
 * The counter only moves forward and an id is never reused. The data is marked dirty only when the counter moves, so a level
 * that never makes a group writes nothing. Later phases add fields (and may split by region) under a higher version.
 */
public final class WorldBrainSaved extends SavedData {
    public static final String NAME = "castlelib_world_brain";
    public static final int VERSION = 1;

    private int version = VERSION;
    private long nextGroupId = 1L;

    public WorldBrainSaved() {
    }

    public static WorldBrainSaved load(CompoundTag tag, HolderLookup.Provider registries) {
        WorldBrainSaved s = new WorldBrainSaved();
        s.version = tag.contains("version") ? tag.getInt("version") : VERSION;
        s.nextGroupId = Math.max(1L, tag.getLong("next_group_id"));
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("version", version);
        tag.putLong("next_group_id", nextGroupId);
        return tag;
    }

    /** The level's data, made on first use (not saved until the counter moves). */
    public static WorldBrainSaved of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(WorldBrainSaved::new, WorldBrainSaved::load, DataFixTypes.LEVEL), NAME);
    }

    /** A new group id, never given before on this level. */
    public long nextGroupId() {
        long id = nextGroupId++;
        setDirty();
        return id;
    }

    public long peekNext() {
        return nextGroupId;
    }

    public int version() {
        return version;
    }
}
