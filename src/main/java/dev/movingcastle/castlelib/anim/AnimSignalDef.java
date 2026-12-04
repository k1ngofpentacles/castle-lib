package dev.movingcastle.castlelib.anim;

import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * One registered animation signal (animation batch 0 part C): a {@code data/<ns>/castlelib/anim_signals/<path>.json} file.
 *
 * @param id       {@code <ns>:<path>}
 * @param tell     a server-decided read: its clip goes on the tell layer
 * @param hold     kept on the entity and re-sent to a late joiner (a staggered body)
 * @param cancels  layers stopped on the entity when the signal starts
 * @param maxTicks the longest duration the server sends
 */
public record AnimSignalDef(ResourceLocation id, boolean tell, boolean hold, List<AnimClipDef.Layer> cancels, int maxTicks) {
    /** The longest {@code max_ticks} a file may name (the clip length cap). */
    public static final int MAX_MAX_TICKS = AnimClipDef.MAX_LENGTH_TICKS;

    public AnimSignalDef {
        cancels = List.copyOf(cancels);
    }

    /** The cancelled layers as a bit set over {@link AnimClipDef.Layer#ordinal()} (the table payload). */
    public int cancelMask() {
        int m = 0;
        for (AnimClipDef.Layer l : cancels) m |= 1 << l.ordinal();
        return m;
    }

    public static List<AnimClipDef.Layer> layersOf(int mask) {
        List<AnimClipDef.Layer> out = new ArrayList<>();
        for (AnimClipDef.Layer l : AnimClipDef.Layer.values()) if ((mask & (1 << l.ordinal())) != 0) out.add(l);
        return out;
    }

    /** The layer named {@code id} ({@code gesture}, {@code tell}, ...), or null. */
    public static AnimClipDef.Layer layerById(String id) {
        for (AnimClipDef.Layer l : AnimClipDef.Layer.values()) if (l.id.equals(id)) return l;
        return null;
    }
}
