package dev.movingcastle.castlelib.client.combat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

/**
 * lq-406c (chief call, {@code docs/consults/castle-lib-own-view-r2-2026-12-04.md} option a; USER {@code docs/showcase/decisions.md:786}
 * parity): {@link PerfectBlockCue} hands the local blocker's two flash particles here while the camera is first person. The world pass
 * draws them as for everyone; then {@code GameRenderer} clears depth and draws the own hand, which covers them. After the hand pass this
 * draws the same two instances once more (same place, life, size, alpha and frame), with the world projection and rotation of that
 * frame and the depth test off, so they show over the shield plate. Idle cost: one {@link HeldFlash#live()} null check per frame.
 */
public final class FlashOverHand {
    private static final HeldFlash<Particle> HELD = new HeldFlash<>(Particle::isAlive);

    private FlashOverHand() {
    }

    private static boolean drawing;

    public static void hold(Particle spark, Particle flash) {
        if (flash instanceof WardFlashParticle w) w.overHand = true;
        HELD.set(spark, flash);
    }

    /** True only inside {@link #draw}: the over-hand draw of the held particles. */
    static boolean drawing() {
        return drawing;
    }

    /** True while the over-hand draw will run this frame (a held flash is live and the own first-person view is drawn). */
    static boolean ownViewNow() {
        return HELD.live() && gate(Minecraft.getInstance());
    }

    public static void clear() {
        HELD.clear();
    }

    /** True when the camera is the local player's first person view with the hand pass drawn. */
    private static boolean gate(Minecraft mc) {
        return HeldFlash.gate(mc.options.getCameraType().isFirstPerson(), mc.getCameraEntity() == mc.player && mc.player != null, mc.options.hideGui);
    }

    /** Called after the hand pass with that frame's world projection and world rotation (the level's particle matrices). */
    public static void draw(GameRenderer renderer, Camera camera, float partialTick, Matrix4f worldProjection, Matrix4f worldRotation) {
        if (!HELD.live()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!gate(mc)) return;
        Matrix4f savedProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting savedSorting = RenderSystem.getVertexSorting();
        Matrix4fStack mv = RenderSystem.getModelViewStack();
        mv.pushMatrix().mul(worldRotation);
        RenderSystem.applyModelViewMatrix();
        renderer.resetProjectionMatrix(worldProjection);
        renderer.lightTexture().turnOnLightLayer();
        drawing = true;
        try {
            drawOne(HELD.first(), camera, partialTick);
            drawOne(HELD.second(), camera, partialTick);
        } finally {
            drawing = false;
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            renderer.lightTexture().turnOffLightLayer();
            mv.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProjection, savedSorting);
        }
    }

    private static void drawOne(Particle p, Camera camera, float partialTick) {
        if (p == null || !p.isAlive()) return;
        Minecraft mc = Minecraft.getInstance();
        RenderSystem.setShader(GameRenderer::getParticleShader);
        BufferBuilder buffer = p.getRenderType().begin(Tesselator.getInstance(), mc.getTextureManager());
        if (buffer == null) return;
        RenderSystem.disableDepthTest();
        p.render(buffer, camera, partialTick);
        MeshData mesh = buffer.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }
}
