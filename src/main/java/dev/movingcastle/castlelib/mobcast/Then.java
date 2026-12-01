package dev.movingcastle.castlelib.mobcast;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

/** Runs {@code move} if {@code trigger} fires within {@code window} ticks. */
public record Then(String move, ResourceLocation trigger, int window) {
    public static final int DEFAULT_WINDOW = MobCastTuning.THEN_WINDOW_TICKS;

    public static final Codec<Then> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("move").forGetter(Then::move),
            ResourceLocation.CODEC.fieldOf("trigger").forGetter(Then::trigger),
            Codec.INT.optionalFieldOf("window", DEFAULT_WINDOW).forGetter(Then::window)
    ).apply(i, Then::new));
}
