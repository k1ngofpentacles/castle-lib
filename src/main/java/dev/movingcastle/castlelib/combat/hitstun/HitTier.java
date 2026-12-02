package dev.movingcastle.castlelib.combat.hitstun;

import javax.annotation.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

/**
 * The five hit tiers of the hitstun council (docs/scouting/castle-research/council/hs-result.md, answers H-1..H-6):
 * base hitstun and poise share per tier live in the {@code hitstun} block of the poise data ({@link HitstunRules}).
 * {@link #TICK} is a beam or channel pulse: no stun, a small poise share, never advances the chain.
 */
public enum HitTier {
    LIGHT("light"),
    MEDIUM("medium"),
    HEAVY("heavy"),
    BREAK("break"),
    TICK("tick");

    public static final Codec<HitTier> CODEC = Codec.STRING.comapFlatMap(
            s -> {
                HitTier t = byId(s);
                return t != null ? DataResult.success(t) : DataResult.error(() -> "unknown hit tier: " + s);
            },
            HitTier::id);

    private final String id;

    HitTier(String id) {
        this.id = id;
    }

    /** The data name ({@code light}, {@code medium}, ...), also the item tag path {@code castlelib:tier/<id>}. */
    public String id() {
        return id;
    }

    /** The tier named {@code id}, or null. */
    @Nullable
    public static HitTier byId(String id) {
        for (HitTier t : values()) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }
}
