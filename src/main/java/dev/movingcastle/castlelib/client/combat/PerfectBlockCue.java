package dev.movingcastle.castlelib.client.combat;

import com.leclowndu93150.thaumaturge.content.particle.ShieldSparkParticleOptions;
import dev.movingcastle.castlelib.combat.window.PerfectBlockFx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;

import java.util.Random;

/**
 * lq-378 point 1 (USER {@code docs/showcase/decisions.md:645}), changed by lq-406a (:786: one particle effect seen by the blocker and by
 * other players alike) and lq-406e part 3 (:844: sparks off the plate's rim; the ring drawn over the hand is retired). On a perfect block
 * the server sends {@link PerfectBlockFx.Payload} to the blocker and everyone tracking it; each client spawns, at that blocker's drawn
 * shield face ({@link ShieldFace#current}: own view for the local blocker, third-person draw for others, a point in front of the body
 * when no frame is fresh):
 * <ul>
 * <li>the core: the host's white shield spark (age 2) and our {@link WardFlashParticle} (2 to 3 ticks), both at the face;</li>
 * <li>{@link RimSparkMath#sparks} vanilla electric-spark particles flying outward in the plate's plane, biased toward the attacker's side,
 * past the rim, living 6 to 8 ticks.</li>
 * </ul>
 * Nothing on the HUD, nothing per tick: only the particles' own ticks. PROVISIONAL(perfect-block-sparks): all numbers are in
 * {@link RimSparkMath} and {@link WardFlashMath}. Registered from {@code AnimSignalClient.init()}.
 */
public final class PerfectBlockCue {
    private static final Random RANDOM = new Random();

    private PerfectBlockCue() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(PerfectBlockFx.ClientEvent.class, PerfectBlockCue::onPerfectBlock);
    }

    private static void onPerfectBlock(PerfectBlockFx.ClientEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.level instanceof ClientLevel level) || event.level() != level) return;
        if (!(level.getEntity(event.payload().entityId()) instanceof LivingEntity entity)) return;
        // createParticle skips LevelRenderer's particle-setting filter: keep "minimal" meaning no particles
        if (mc.options.particles().get() == ParticleStatus.MINIMAL) return;
        ShieldFace.Face face = ShieldFace.current(entity);
        // the white contact flash: the host's shield spark (white, alpha 1, additive, 0.7 blocks across, age 2), at the face
        ShieldSparkParticleOptions spark = new ShieldSparkParticleOptions(WardFlashMath.SPARK_COLOR, 1.0F, WardFlashMath.SPARK_SCALE, WardFlashMath.SPARK_AGE, 0, true);
        mc.particleEngine.createParticle(spark, face.x(), face.y(), face.z(), 0.0, 0.0, 0.0);
        // the ward flash: our own quad on the face, 0.02 off it, along the normal
        Vector3f n = new Vector3f(face.nx(), face.ny(), face.nz());
        mc.particleEngine.add(new WardFlashParticle(level, face.x() + n.x * WardFlashMath.OFF_FACE, face.y() + n.y * WardFlashMath.OFF_FACE,
                face.z() + n.z * WardFlashMath.OFF_FACE, n));
        // the sparks: vanilla electric sparks (white-blue, glowing), velocity times 4 undoes the provider's 0.25 factor, life set after
        double ox = face.x() + n.x * WardFlashMath.OFF_FACE, oy = face.y() + n.y * WardFlashMath.OFF_FACE, oz = face.z() + n.z * WardFlashMath.OFF_FACE;
        float k = 1F / RimSparkMath.PROVIDER_SPEED_FACTOR;
        PerfectBlockFx.Payload p = event.payload();
        for (RimSparkMath.Spark s : RimSparkMath.sparks(RANDOM, face.nx(), face.ny(), face.nz(), p.dx(), p.dy(), p.dz())) {
            Particle particle = mc.particleEngine.createParticle(ParticleTypes.ELECTRIC_SPARK, ox, oy, oz, s.vx() * k, s.vy() * k, s.vz() * k);
            if (particle == null) continue;
            particle.setLifetime(s.life());
            particle.friction = RimSparkMath.FRICTION; // lq-406e part 4: slows hard (vanilla's 0.96 floats); field opened in accesstransformer.cfg
            particle.scale(RimSparkMath.SPARK_SCALE);
        }
    }
}
