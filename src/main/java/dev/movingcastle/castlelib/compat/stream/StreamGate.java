package dev.movingcastle.castlelib.compat.stream;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * The gates of the Axe of the Stream's shared core. Every class that names a Dynamic Trees type lives under
 * {@code compat/stream/dt} and is reached only when {@link #dtLoaded()}; the one Sable Trees class is
 * {@link SableTreesLink}, reached only when {@link #sableTreesLoaded()}. Thaumaturge is a required dependency, so its
 * types may appear in any stream class.
 */
public final class StreamGate {
    /** The axe the stream belongs to: Thaumaturge's elemental axe, matched by registry id. */
    public static final ResourceLocation STREAM_AXE = ResourceLocation.fromNamespaceAndPath("thaumaturge", "elemental_axe");

    private StreamGate() {
    }

    public static boolean isStreamAxe(ItemStack stack) {
        return !stack.isEmpty() && STREAM_AXE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static boolean dtLoaded() {
        return ModList.get() != null && ModList.get().isLoaded("dynamictrees");
    }

    public static boolean sableTreesLoaded() {
        return ModList.get() != null && ModList.get().isLoaded("sabletrees");
    }
}
