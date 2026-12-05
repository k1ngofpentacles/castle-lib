package dev.movingcastle.castlelib.client.combat;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.GlowParticle;
import net.minecraft.client.particle.SpriteSet;

/**
 * lq-406e part 5: the vanilla electric spark (same class, sprite set and colour as {@code GlowParticle.ElectricSparkProvider} makes), but its
 * drawn size falls to {@link RimSparkMath#END_SIZE} of its birth size by the end of its life. Not registered as a particle type: the cue builds it
 * directly from the electric spark's own sprite set. Client only.
 */
public final class RimSparkParticle extends GlowParticle {
    /** {@code (vx, vy, vz)} is the velocity in blocks per tick, as the spark should move (no provider factor). */
    public RimSparkParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, int life, SpriteSet sprites) {
        super(level, x, y, z, 0.0, 0.0, 0.0, sprites);
        this.setColor(1.0F, 0.9F, 1.0F);
        this.setParticleSpeed(vx, vy, vz);
        this.setLifetime(life);
        this.friction = RimSparkMath.FRICTION;
        this.quadSize *= RimSparkMath.SPARK_SCALE;
    }

    @Override
    public float getQuadSize(float partialTick) {
        return this.quadSize * RimSparkMath.sizeFactor(this.age + partialTick, this.lifetime);
    }
}
