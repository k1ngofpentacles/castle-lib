package dev.movingcastle.castlelib.mixin.client.rig;

import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** Rig P1: the bake swaps a part's cube list ({@code private final List<Cube> cubes}, vanilla ModelPart.java:32). */
@Mixin(value = ModelPart.class, remap = false)
public interface ModelPartAccessor {
    @Accessor("cubes")
    List<ModelPart.Cube> castlelib$cubes();

    /** Bone chain part 3: the direct children (to find a skeleton root from a model that keeps only a child). */
    @Accessor("children")
    java.util.Map<String, ModelPart> castlelib$children();

    @Mutable
    @Accessor("cubes")
    void castlelib$setCubes(List<ModelPart.Cube> cubes);
}
