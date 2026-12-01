package dev.movingcastle.castlelib.mobcast;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.world.item.ItemStack;

/** What a caster holds: main, off, bracelet, instrument. Each is optional. */
public record Loadout(Optional<ItemStack> main, Optional<ItemStack> off, Optional<ItemStack> bracelet,
                      Optional<ItemStack> instrument) {
    public static final Loadout EMPTY = new Loadout(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

    public static final Codec<Loadout> CODEC = RecordCodecBuilder.create(i -> i.group(
            ItemStack.CODEC.optionalFieldOf("main").forGetter(Loadout::main),
            ItemStack.CODEC.optionalFieldOf("off").forGetter(Loadout::off),
            ItemStack.CODEC.optionalFieldOf("bracelet").forGetter(Loadout::bracelet),
            ItemStack.CODEC.optionalFieldOf("instrument").forGetter(Loadout::instrument)
    ).apply(i, Loadout::new));
}
