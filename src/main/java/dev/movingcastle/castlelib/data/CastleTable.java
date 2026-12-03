package dev.movingcastle.castlelib.data;

import com.mojang.serialization.Codec;
import dev.movingcastle.castlelib.util.GuardedListeners;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * A patchable data table: the handle {@link CastleTables#register} returns. Reading is lock-free (one volatile
 * snapshot). Server side only; there is no client sync in this part.
 */
public final class CastleTable<T> {
    /** One published load: immutable entries and the WARN lines it produced. */
    record Snapshot<T>(Map<ResourceLocation, T> entries, List<String> warnings) {
    }

    final ResourceLocation id;
    final String path;
    final Codec<T> codec;
    private final GuardedListeners<Runnable> loadListeners;
    private volatile Snapshot<T> snapshot = new Snapshot<>(Map.of(), List.of());
    private volatile int generation;

    CastleTable(ResourceLocation id, String path, Codec<T> codec) {
        this.id = id;
        this.path = path;
        this.codec = codec;
        this.loadListeners = new GuardedListeners<>("castlelib table " + id);
    }

    public ResourceLocation id() {
        return id;
    }

    /** The folder read, below {@code data/<namespace>/}. */
    public String path() {
        return path;
    }

    /** The entry with this id (its file id, folder and {@code .json} removed), or null. */
    @Nullable
    public T get(ResourceLocation entryId) {
        return snapshot.entries.get(entryId);
    }

    /** Every entry of the current snapshot, immutable, in id order. */
    public Map<ResourceLocation, T> all() {
        return snapshot.entries;
    }

    /** Goes up by one at each publish; callers cache derived data against it. */
    public int generation() {
        return generation;
    }

    /** The WARN lines of the current snapshot (bad entries, missing patch targets), for tooling and tests. */
    public List<String> warnings() {
        return snapshot.warnings;
    }

    /** Runs after each publish, when {@link #generation()} has already gone up. A listener that throws three times is dropped. */
    public void onLoad(Runnable listener) {
        loadListeners.add(listener);
    }

    @SuppressWarnings("unchecked")
    void publish(Snapshot<?> next) {
        this.snapshot = (Snapshot<T>) next;
        this.generation++;
        if (!loadListeners.isEmpty()) {
            loadListeners.forEach((r, a) -> r.run(), null);
        }
    }
}
