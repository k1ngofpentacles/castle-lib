package dev.movingcastle.castlelib.mixin.client.rig;

import net.minecraft.client.model.geom.builders.CubeDefinition;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.core.Direction;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Set;

/** Rig P1: what vanilla CubeDefinition.bake passes to the Cube constructor (all private final fields). */
@Mixin(value = CubeDefinition.class, remap = false)
public interface CubeDefinitionAccessor {
    @Accessor("origin")
    Vector3f castlelib$origin();

    @Accessor("dimensions")
    Vector3f castlelib$dimensions();

    @Accessor("grow")
    CubeDeformation castlelib$grow();

    @Accessor("mirror")
    boolean castlelib$mirror();

    @Accessor("texCoord")
    UVPair castlelib$texCoord();

    @Accessor("texScale")
    UVPair castlelib$texScale();

    @Accessor("visibleFaces")
    Set<Direction> castlelib$visibleFaces();
}
