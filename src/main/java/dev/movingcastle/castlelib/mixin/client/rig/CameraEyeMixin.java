package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.RigEyeCamera;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * lq-440 part A, PROVISIONAL(eye-on-the-neck): at RETURN of {@code Camera.setup(BlockGetter, Entity, boolean, boolean, float)} (vanilla
 * Camera.java:47; NeoForge's version posts ComputeCameraAngles first), the first-person camera takes the eye offset of
 * {@link dev.movingcastle.castlelib.rig.RigEye}. Third person (detached) keeps vanilla's camera; the head bows in the model instead.
 */
@Mixin(value = Camera.class, remap = false)
public abstract class CameraEyeMixin {
    private static final double[] SCRATCH = new double[3];

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(method = "setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V", at = @At("RETURN"))
    private void castlelib$eyeOnNeck(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partial, CallbackInfo ci) {
        if (detached || !RigEyeCamera.applies(entity)) return;
        double[] d = SCRATCH;
        RigEyeCamera.worldOffset(entity, partial, d);
        Vec3 p = ((Camera) (Object) this).getPosition();
        setPosition(p.x + d[0], p.y + d[1], p.z + d[2]);
    }
}
