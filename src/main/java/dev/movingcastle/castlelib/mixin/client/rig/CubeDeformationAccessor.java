package dev.movingcastle.castlelib.mixin.client.rig;

import net.minecraft.client.model.geom.builders.CubeDeformation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Rig P1: the grow (package-private {@code growX/Y/Z} of vanilla CubeDeformation). */
@Mixin(value = CubeDeformation.class, remap = false)
public interface CubeDeformationAccessor {
    @Accessor("growX")
    float castlelib$growX();

    @Accessor("growY")
    float castlelib$growY();

    @Accessor("growZ")
    float castlelib$growZ();
}
