package dev.movingcastle.castlelib.mixin.client.rig;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.movingcastle.castlelib.client.rig.RigLayers;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Rig P1: wraps {@code LayerDefinition.bakeRoot()} inside {@code EntityModelSet.bakeLayer} (vanilla EntityModelSet.java,
 * as Bendable Cuboids does): vanilla bakes, then {@link RigLayers#bake} swaps the chained cubes of registered layers.
 * Unregistered layers get vanilla's part untouched.
 */
@Mixin(value = EntityModelSet.class, remap = false)
public abstract class EntityModelSetRigMixin {
    @WrapOperation(method = "bakeLayer(Lnet/minecraft/client/model/geom/ModelLayerLocation;)Lnet/minecraft/client/model/geom/ModelPart;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/model/geom/builders/LayerDefinition;bakeRoot()Lnet/minecraft/client/model/geom/ModelPart;"))
    private ModelPart castlelib$bakeRig(LayerDefinition definition, Operation<ModelPart> original,
                                       @Local(argsOnly = true) ModelLayerLocation layer) {
        return RigLayers.bake(layer, definition, original.call(definition));
    }
}
