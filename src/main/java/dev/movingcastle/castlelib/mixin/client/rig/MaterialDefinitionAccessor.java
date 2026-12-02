package dev.movingcastle.castlelib.mixin.client.rig;

import net.minecraft.client.model.geom.builders.MaterialDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Rig P1: texture size (package-private {@code xTexSize}, {@code yTexSize} of vanilla MaterialDefinition). */
@Mixin(value = MaterialDefinition.class, remap = false)
public interface MaterialDefinitionAccessor {
    @Accessor("xTexSize")
    int castlelib$xTexSize();

    @Accessor("yTexSize")
    int castlelib$yTexSize();
}
