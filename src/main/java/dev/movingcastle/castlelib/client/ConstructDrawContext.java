package dev.movingcastle.castlelib.client;

import com.leclowndu93150.thaumaturge.api.research.ResearchConstruct;
import org.jetbrains.annotations.Nullable;

/**
 * Client-only slot telling the draw hook which construct the next block preview belongs to. Set by the mixins at the host
 * places that build the block map, cleared when the preview (or the page) is done, so an unrelated block preview never
 * draws creatures. Render thread only, no synchronisation.
 */
public final class ConstructDrawContext {
    @Nullable
    static ResearchConstruct construct;
    /** Highest visible layer (the host's {@code pos.y <= layer}); -1 = all. */
    static int layer = -1;

    private ConstructDrawContext() {
    }

    /** Bookmark and JEI: whole construct. */
    public static void set(ResearchConstruct c) {
        construct = c;
        layer = -1;
    }

    /** Book page: the screen's visible layer, taken at the head of renderConstructInsert. */
    public static void setLayer(int visibleLayer) {
        layer = visibleLayer;
    }

    /** Book page: the construct, set where the host builds the block map (keeps the layer). */
    public static void setConstruct(ResearchConstruct c) {
        construct = c;
    }

    public static void clear() {
        construct = null;
        layer = -1;
    }
}
