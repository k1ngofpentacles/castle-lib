package dev.movingcastle.castlelib.combat.posture;

import java.util.Locale;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

/**
 * Where a posture weapon is (combat slice, design docs/design/combat-slice-sword-mace.md 3.1): {@code carry} the weapon down
 * (the default), {@code high} raised at the weapon-side shoulder, {@code low} at the opposite hip (where a descending cut ends),
 * {@code point} extended (where a thrust ends). Raised means any posture but {@code carry}. The ordinal is the argument of the
 * {@code castlelib:posture} signal (0 carry, 1 high, 2 low, 3 point).
 */
public enum Posture {
    CARRY, HIGH, LOW, POINT;

    /** The name in data files ({@code carry}, {@code high}, {@code low}, {@code point}). */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean raised() {
        return this != CARRY;
    }

    public static final Codec<Posture> CODEC = Codec.STRING.comapFlatMap(s -> {
        for (Posture p : values()) {
            if (p.id().equals(s)) {
                return DataResult.success(p);
            }
        }
        return DataResult.error(() -> "unknown posture '" + s + "' (carry, high, low, point)");
    }, Posture::id);
}
