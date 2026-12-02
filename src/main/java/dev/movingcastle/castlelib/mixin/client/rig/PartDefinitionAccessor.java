package dev.movingcastle.castlelib.mixin.client.rig;

import net.minecraft.client.model.geom.builders.CubeDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** Rig P1: a part definition's cubes ({@code private final List<CubeDefinition> cubes}). */
@Mixin(value = PartDefinition.class, remap = false)
public interface PartDefinitionAccessor {
    @Accessor("cubes")
    List<CubeDefinition> castlelib$cubes();
}
