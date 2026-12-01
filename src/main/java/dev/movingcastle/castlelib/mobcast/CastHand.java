package dev.movingcastle.castlelib.mobcast;

import com.mojang.serialization.Codec;
import java.util.Locale;
import net.minecraft.util.StringRepresentable;

/** Which hand a move telegraphs from. JSON names are lowercase: main, off, bracelet. */
public enum CastHand implements StringRepresentable {
    MAIN, OFF, BRACELET;

    public static final Codec<CastHand> CODEC = StringRepresentable.fromEnum(CastHand::values);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
