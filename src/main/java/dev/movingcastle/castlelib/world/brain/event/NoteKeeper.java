package dev.movingcastle.castlelib.world.brain.event;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;

/**
 * Keeps the "left out" notes a cast would print: the {@code limit} candidates with the smallest ids (the one-pass cast listed
 * candidates in id order and stopped at the limit). A note is stored as an id, a type and a constant reason; its text is built only
 * for the notes that are kept, so a cast over hundreds of candidates builds at most {@code limit} strings.
 */
final class NoteKeeper {
    private final int limit;
    private final int[] ids;
    private final EntityType<?>[] types;
    private final String[] reasons;
    private int count;

    NoteKeeper(int limit) {
        this.limit = limit;
        this.ids = new int[limit];
        this.types = new EntityType<?>[limit];
        this.reasons = new String[limit];
    }

    void add(int id, EntityType<?> type, String reason) {
        if (count == limit && id >= ids[count - 1]) {
            return;
        }
        int at = count < limit ? count : limit - 1;
        while (at > 0 && ids[at - 1] > id) {
            ids[at] = ids[at - 1];
            types[at] = types[at - 1];
            reasons[at] = reasons[at - 1];
            at--;
        }
        ids[at] = id;
        types[at] = type;
        reasons[at] = reason;
        if (count < limit) {
            count++;
        }
    }

    List<String> texts() {
        List<String> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            out.add("#" + ids[i] + " " + BuiltInRegistries.ENTITY_TYPE.getKey(types[i]) + ": " + reasons[i]);
        }
        return out;
    }
}
