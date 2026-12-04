package dev.movingcastle.castlelib.api.anim;

import dev.movingcastle.castlelib.rig.anim.AnimClipDef;

/**
 * Unfrozen before Castle Lib animation 1.0: names may change.
 *
 * <p>The animation layers a clip can sit in, bottom to top (design castle-lib-animation-api "The layers"). {@code correct}
 * (Castle Lib's own limits) is above all of them and is not a layer a clip can name; {@code base} is what vanilla and
 * other mods wrote before Castle Lib's layers run.
 */
public enum AnimLayer {
    LOCOMOTION(AnimClipDef.Layer.LOCOMOTION),
    GESTURE(AnimClipDef.Layer.GESTURE),
    ACTION(AnimClipDef.Layer.ACTION),
    /** Server-decided reads (flinch, stagger, the dodge roll): clips started by a signal, plus the local player's predicted one. */
    TELL(AnimClipDef.Layer.TELL),
    /** Additive: breath, aim, tremor; capped on the groups the tell layer holds. */
    OFFSET(AnimClipDef.Layer.OFFSET);

    private final AnimClipDef.Layer layer;

    AnimLayer(AnimClipDef.Layer layer) {
        this.layer = layer;
    }

    /** The internal layer this one names. */
    public AnimClipDef.Layer layer() {
        return layer;
    }

    public static AnimLayer of(AnimClipDef.Layer layer) {
        for (AnimLayer l : values()) if (l.layer == layer) return l;
        throw new IllegalArgumentException(String.valueOf(layer));
    }
}
