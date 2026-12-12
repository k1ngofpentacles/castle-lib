package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.RigEyeCamera;
import dev.movingcastle.castlelib.client.rig.RigHeadEyeRecord;
import dev.movingcastle.castlelib.client.rig.RollView;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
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

    /**
     * One-pass own body (part 1 item 4): at the HEAD of the same {@code Camera.setup}, before the camera moves, the local player's model is posed for this
     * frame (c80, first person, own body on; nothing otherwise), so the camera below takes this frame's head.
     */
    @Inject(method = "setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V", at = @At("HEAD"))
    private void castlelib$posePass(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partial, CallbackInfo ci) {
        RigEyeCamera.beforeSetup(entity, detached, partial);
    }

    @Inject(method = "setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V", at = @At("RETURN"))
    private void castlelib$eyeOnNeck(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partial, CallbackInfo ci) {
        double[] d = SCRATCH;
        Vec3 p = ((Camera) (Object) this).getPosition();
        if (detached) {
            RigEyeCamera.notApplied();
            RollView.easeOutReset();
            return;
        }
        if (!RigEyeCamera.applies(entity)) {
            RigEyeCamera.resetFloorState(); // crawl, swim or glide after a roll, then back: a stale floor push or wall pull must not pop back
            if (RigEyeCamera.exitOffset(entity, partial, d)) setPosition(p.x + d[0], p.y + d[1], p.z + d[2]); // ease out of the posed eye, no snap
            castlelib$orientationEase(entity, partial);
            return;
        }
        RigEyeCamera.cameraOffset(entity, partial, p.x, p.y, p.z, d, rotation); // rotation: still the look's here; the roll's orientation is previewed from it
        setPosition(p.x + d[0], p.y + d[1], p.z + d[2]);
        // DECIDED(own-view-follows-head-orientation, USER 2026-12-12, It passes (ROLL_FROM_THE_SIDE, ROLL_YOUR_OWN_VIEW)): scope DECIDED by the USER 2026-12-11, whole-body tumbles only (rolls now; knockdowns, falls, getting up when
        // they exist); sprint, walk, flinches and attacks never turn the view. The client option keep_view_level (off by default) keeps the orientation on the look.
        // A clip with "view_follows_head" (the rolls) turns the camera with the drawn head. The camera's own
        // rotation quaternion is set (the one Camera.rotation() hands to the view matrix and the frustum, as Camera.setRotation does with a roll), then the
        // look vectors are recomputed from it. Nothing else of vanilla's is touched: xRot/yRot stay the look's (what reads them keeps the look).
        if (RollView.cameraActive() && RigHeadEyeRecord.drivesView() && RollView.applyToCamera(rotation)) {
            castlelib$FORWARDS.rotate(rotation, forwards);
            castlelib$UP.rotate(rotation, up);
            castlelib$LEFT.rotate(rotation, left);
        } else {
            castlelib$orientationEase(entity, partial); // the head's orientation stopped applying (death, a stale record): ease back to the look, no snap
        }
    }

    private void castlelib$orientationEase(Entity entity, float partial) {
        double now = entity instanceof net.minecraft.world.entity.LivingEntity living ? living.tickCount + (double) partial : 0.0;
        if (RollView.easeOut(rotation, now)) {
            castlelib$FORWARDS.rotate(rotation, forwards);
            castlelib$UP.rotate(rotation, up);
            castlelib$LEFT.rotate(rotation, left);
        }
    }

    @Shadow
    @Final
    private Quaternionf rotation;
    @Shadow
    @Final
    private Vector3f forwards;
    @Shadow
    @Final
    private Vector3f up;
    @Shadow
    @Final
    private Vector3f left;
    // vanilla Camera's own constants (Camera.java:26-28)
    private static final Vector3f castlelib$FORWARDS = new Vector3f(0F, 0F, -1F);
    private static final Vector3f castlelib$UP = new Vector3f(0F, 1F, 0F);
    private static final Vector3f castlelib$LEFT = new Vector3f(-1F, 0F, 0F);
}
