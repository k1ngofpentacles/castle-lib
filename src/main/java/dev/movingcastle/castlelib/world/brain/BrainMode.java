package dev.movingcastle.castlelib.world.brain;

import net.minecraft.util.StringRepresentable;

/** How the brain treats a mob type (RULING Q2/Q3): {@code directed} may be given orders, {@code observed} is only indexed. */
public enum BrainMode implements StringRepresentable {
    NONE("none"),
    DIRECTED("directed"),
    OBSERVED("observed");

    public static final com.mojang.serialization.Codec<BrainMode> CODEC = StringRepresentable.fromEnum(BrainMode::values);

    private final String key;

    BrainMode(String key) {
        this.key = key;
    }

    @Override
    public String getSerializedName() {
        return key;
    }
}
