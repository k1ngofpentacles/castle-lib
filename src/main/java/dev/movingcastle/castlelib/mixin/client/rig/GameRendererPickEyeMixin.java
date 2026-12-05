package dev.movingcastle.castlelib.mixin.client.rig;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.movingcastle.castlelib.rig.RigEye;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * lq-440 part B, PROVISIONAL(eye-on-the-neck): the crosshair pick starts from {@link RigEye#eyePosition} for the local player, first or third
 * person (vanilla's private {@code GameRenderer.pick(Entity, double, double, float)}, GameRenderer.java:807-824, reads the camera entity's eye;
 * the camera entity is the player, so third person uses the same eye read and the same wrap). Two wraps inside that one method only: the eye
 * read, and the block ray {@code Entity.pick(double, float, boolean)} (Entity.java:1599-1604, which reads the eye itself). Other callers of
 * {@code Entity.pick} (mods) are untouched. Idle: one identity check.
 */
@Mixin(value = GameRenderer.class, remap = false)
public abstract class GameRendererPickEyeMixin {
    private static final String PICK = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;";

    @WrapOperation(method = PICK,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyePosition(F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 castlelib$pickEye(Entity entity, float partial, Operation<Vec3> original) {
        Minecraft mc = Minecraft.getInstance();
        if (entity == mc.player && mc.player != null) return RigEye.eyePosition(mc.player, partial);
        return original.call(entity, partial);
    }

    @WrapOperation(method = PICK,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;pick(DFZ)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult castlelib$pickBlockRay(Entity entity, double reach, float partial, boolean fluids, Operation<HitResult> original) {
        Minecraft mc = Minecraft.getInstance();
        if (entity != mc.player || mc.player == null) return original.call(entity, reach, partial, fluids);
        Vec3 from = RigEye.eyePosition(mc.player, partial);
        Vec3 view = entity.getViewVector(partial);
        Vec3 to = from.add(view.x * reach, view.y * reach, view.z * reach);
        return entity.level().clip(new ClipContext(from, to, ClipContext.Block.OUTLINE,
                fluids ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE, entity));
    }
}
