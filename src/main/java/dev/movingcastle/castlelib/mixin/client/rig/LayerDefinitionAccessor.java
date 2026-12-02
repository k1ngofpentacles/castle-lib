package dev.movingcastle.castlelib.mixin.client.rig;

import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MaterialDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Rig P1: the layer's mesh and texture size (private final fields of vanilla LayerDefinition). */
@Mixin(value = LayerDefinition.class, remap = false)
public interface LayerDefinitionAccessor {
    @Accessor("mesh")
    MeshDefinition castlelib$mesh();

    @Accessor("material")
    MaterialDefinition castlelib$material();
}
