package dev.movingcastle.castlelib.client.combat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * lq-378: the perfect block's ward flash, off a shield's face. Draws the host's own sprite sheet by reference
 * ({@code thaumaturge:textures/particle/ward_flash.png}, the author's asset permission; nothing is copied into the jar), on a quad that
 * faces along the shield's normal (not the camera) with a random roll, translucent and full bright. Size, life and alpha ramp are the
 * host's numbers ({@link WardFlashMath}). Client only; compile-only in the pack test (not verified in game).
 */
public final class WardFlashParticle extends SingleQuadParticle {
    public static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("thaumaturge", "textures/particle/ward_flash.png");
    private static final int EMISSIVE_LIGHT = 0xF000F0;

    /** Binds the host's sheet itself (not the particle atlas); translucent, no depth write so it never punches a hole in the spark. */
    public static final ParticleRenderType RENDER_TYPE = new ParticleRenderType() {
        @Override
        public BufferBuilder begin(Tesselator tesselator, TextureManager textures) {
            RenderSystem.setShader(GameRenderer::getParticleShader);
            RenderSystem.setShaderTexture(0, TEXTURE);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            return tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        }

        @Override
        public String toString() {
            return "CASTLELIB_WARD_FLASH";
        }
    };

    private final Quaternionf rotation = new Quaternionf();
    private int frame;

    /** {@code (x, y, z)} is the quad's centre (already off the face); {@code normal} points outward from the shield. */
    public WardFlashParticle(ClientLevel level, double x, double y, double z, Vector3f normal) {
        super(level, x, y, z);
        this.xd = 0.0;
        this.yd = 0.0;
        this.zd = 0.0;
        this.gravity = 0F;
        this.hasPhysics = false;
        this.lifetime = WardFlashMath.BASE_LIFE + this.random.nextInt(WardFlashMath.LIFE_JITTER);
        this.quadSize = WardFlashMath.halfExtent(this.random.nextGaussian());
        this.alpha = 0F;
        this.setSize(0.01F, 0.01F);
        WardFlashMath.faceRotation(normal, (float) Math.toRadians(this.random.nextInt(360)), this.rotation);
    }

    @Override
    public void tick() {
        super.tick();
        if (this.removed) return;
        this.alpha = WardFlashMath.alpha(this.age, this.lifetime);
        this.frame = WardFlashMath.frameIndex((float) this.age / (float) this.lifetime);
    }

    /** lq-406c: the local blocker's flash, drawn over the hand pass by {@link FlashOverHand}; the world pass skips it then, so it is drawn once. */
    boolean overHand;

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partialTick) {
        if (this.overHand && !FlashOverHand.drawing() && FlashOverHand.ownViewNow()) return;
        this.renderRotatedQuad(buffer, camera, new Quaternionf(this.rotation), partialTick);
    }

    @Override
    protected int getLightColor(float partialTick) {
        return EMISSIVE_LIGHT;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return RENDER_TYPE;
    }

    @Override
    protected float getU0() {
        return (float) this.frame / WardFlashMath.FRAMES;
    }

    @Override
    protected float getU1() {
        return (float) (this.frame + 1) / WardFlashMath.FRAMES;
    }

    @Override
    protected float getV0() {
        return 0F;
    }

    @Override
    protected float getV1() {
        return 1F;
    }
}
