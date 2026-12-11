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
 * {@link dev.movingcastle.castlelib.rig.RigEye}, or, with {@code own_body_view = c80}, the eye of the posed head part
 * ({@link dev.movingcastle.castlelib.client.rig.RigHeadEyeRecord}). Third person (detached) keeps vanilla's camera; the head bows in the model instead.
 */
@Mixin(value = Camera.class, remap = false)
public abstract class CameraEyeMixin {
    private static final double[] SCRATCH = new double[3];

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Inject(method = "setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V", at = @At("RETURN"))
    private void castlelib$eyeOnNeck(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partial, CallbackInfo ci) {
        double[] d = SCRATCH;
        Vec3 p = ((Camera) (Object) this).getPosition();
        if (detached) {
            RigEyeCamera.notApplied();
            return;
        }
        if (!RigEyeCamera.applies(entity)) {
            if (RigEyeCamera.exitOffset(entity, partial, d)) setPosition(p.x + d[0], p.y + d[1], p.z + d[2]); // ease out of the posed eye, no snap
            return;
        }
        RigEyeCamera.cameraOffset(entity, partial, p.x, p.y, p.z, d);
        setPosition(p.x + d[0], p.y + d[1], p.z + d[2]);
    }
}
