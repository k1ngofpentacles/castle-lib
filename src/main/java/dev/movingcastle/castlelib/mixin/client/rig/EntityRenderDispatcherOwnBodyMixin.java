package dev.movingcastle.castlelib.mixin.client.rig;

import dev.movingcastle.castlelib.client.rig.OwnBodyDraw;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * One-pass own body, part 3 item 2: the fire billboard the dispatcher draws around a burning entity ({@code EntityRenderDispatcher.render}:
 * {@code if (entity.displayFireAnimation()) renderFlame(...)}, vanilla EntityRenderDispatcher.java:160) is not drawn for the own body while it is drawn in
 * the world pass: it would fill the screen from inside; vanilla's screen fire overlay shows the burning instead. Every other entity, and Iris's shadow pass
 * (it never raises {@link OwnBodyDraw#worldDrawing}), is untouched: one static boolean read per flame drawn.
 */
@Mixin(value = EntityRenderDispatcher.class, remap = false)
public abstract class EntityRenderDispatcherOwnBodyMixin {
    @Inject(method = "renderFlame", at = @At("HEAD"), cancellable = true)
    private void castlelib$noOwnFlame(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers, Entity entity,
                                      org.joml.Quaternionf orientation, CallbackInfo ci) {
        if (OwnBodyDraw.skipFlame(entity)) ci.cancel();
    }
}
