package dev.movingcastle.castlelib.anim;

import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Animation batch 1 needs, item 4 (council anim-1 ruling 3: only the server fills the top layer): a binding row whose signal is
 * a tell but whose clip is not on the {@code tell} layer is a pack-maker mistake, because an emote can never hide a stagger.
 * It is a warning, never a refusal: the row still plays. Pure, so a test needs no client. Each row warns once per table: the
 * owner calls {@link #reset} when a new signal table arrives and {@link #check} after the table or the rows change.
 */
public final class TellBindingCheck {
    private final Set<BindingTable.Row> warned = new HashSet<>();

    /** Forget what was warned: a new signal table has arrived. */
    public void reset() {
        warned.clear();
    }

    /** The finding for one row, or null: the row binds a tell signal to a clip that is not on the tell layer. */
    public static String finding(BindingTable.Row row, Predicate<ResourceLocation> isTell, Function<ResourceLocation, AnimClipDef.Layer> clipLayer) {
        if (row.signal() == null || !isTell.test(row.signal())) return null;
        AnimClipDef.Layer layer = clipLayer.apply(row.clip());
        if (layer == null || layer == AnimClipDef.Layer.TELL) return null; // a clip that does not exist (yet) is skipped
        return "binding " + row.source() + " row " + row.index() + ": signal " + row.signal() + " is a tell, but its clip " + row.clip()
                + " is on layer " + layer.id + ", not tell; only the server fills the tell layer, so this row cannot beat a stagger";
    }

    /** Every finding of {@code rows} (no memory): what {@code /castlelib anim lint} lists. */
    public static List<String> findings(List<BindingTable.Row> rows, Predicate<ResourceLocation> isTell, Function<ResourceLocation, AnimClipDef.Layer> clipLayer) {
        List<String> out = new ArrayList<>();
        for (BindingTable.Row r : rows) {
            String f = finding(r, isTell, clipLayer);
            if (f != null) out.add(f);
        }
        return out;
    }

    /** The findings of rows not warned about since the last {@link #reset}; marks them warned. */
    public List<String> newFindings(List<BindingTable.Row> rows, Predicate<ResourceLocation> isTell, Function<ResourceLocation, AnimClipDef.Layer> clipLayer) {
        List<String> out = new ArrayList<>();
        for (BindingTable.Row r : rows) {
            String f = finding(r, isTell, clipLayer);
            if (f != null && warned.add(r)) out.add(f);
        }
        return out;
    }
}
