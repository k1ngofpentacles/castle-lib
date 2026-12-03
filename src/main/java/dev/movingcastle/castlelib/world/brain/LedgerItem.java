package dev.movingcastle.castlelib.world.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * A ledger item (RULING Q2): {@code (kind, key, state)}. The kind is registered by id in {@link LedgerKinds}; the key names the
 * thing within its kind; the state is that kind's own tag. Shape only in phase 1a: nothing saves, syncs or reads these yet.
 */
public record LedgerItem(ResourceLocation kind, String key, CompoundTag state) {
    public LedgerItem {
        if (kind == null || key == null) {
            throw new IllegalArgumentException("a ledger item needs a kind and a key");
        }
        state = state == null ? new CompoundTag() : state.copy();
    }

    /** A copy of the state (the record never hands out its own tag). */
    @Override
    public CompoundTag state() {
        return state.copy();
    }
}
