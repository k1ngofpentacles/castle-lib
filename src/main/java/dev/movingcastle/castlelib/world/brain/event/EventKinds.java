package dev.movingcastle.castlelib.world.brain.event;

import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/** The event kinds, registered by id in code. A duplicate id throws. */
public final class EventKinds {
    private static final Map<ResourceLocation, EventKind> KINDS = new LinkedHashMap<>();

    private EventKinds() {
    }

    public static synchronized void register(EventKind kind) {
        if (KINDS.putIfAbsent(kind.id(), kind) != null) {
            throw new IllegalStateException("event kind " + kind.id() + " is already registered");
        }
    }

    @Nullable
    public static synchronized EventKind get(ResourceLocation id) {
        return KINDS.get(id);
    }
}
