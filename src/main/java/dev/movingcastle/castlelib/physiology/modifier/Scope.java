package dev.movingcastle.castlelib.physiology.modifier;

import com.mojang.serialization.Codec;

import net.minecraft.util.StringRepresentable;

/** Where a modifier source lives (horizons §5): the body (cleared at death) or the soul (copied through death). */
public enum Scope implements StringRepresentable {
    BODY("body"), SOUL("soul");

    public static final Codec<Scope> CODEC = StringRepresentable.fromEnum(Scope::values);
    private final String name;

    Scope(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
