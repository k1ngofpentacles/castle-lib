package dev.movingcastle.castlelib.client.combat;

import com.leclowndu93150.thaumaturge.content.particle.ShieldSparkParticleOptions;
import dev.movingcastle.castlelib.anim.AnimSignalWiring;
import dev.movingcastle.castlelib.client.anim.AnimSignalCueEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;

/**
 * lq-378 point 1 (look card F1 + P1 + S1, USER {@code docs/showcase/decisions.md:645}), changed by lq-406a (USER
 * {@code docs/showcase/decisions.md:786}: the flash is a particle effect seen by the blocker and by other players alike): on a perfect
 * block, the host's ward flash sprite sheet blooms off the blocker's shield face and a white flash sits at the contact. Every blocker,
 * the local player in any camera included, gets the same two world particles at {@link ShieldFace#current}. For the local player in
 * first person that face is the one {@link ShieldFace#recordFirstPerson} carries from the hand pass to the world
 * ({@link dev.movingcastle.castlelib.client.cast.CastTip#firstPersonToWorld}), so the effect starts at the drawn shield. Nothing on
 * the HUD. Nothing per tick: it listens to
 * {@link AnimSignalCueEvent} and starts one flash per perfect block. Registered from {@code AnimSignalClient.init()}. The
 * "bright ring" sound is not here (an audio round); the shield's own block sound already plays.
 */
public final class PerfectBlockCue {
    private PerfectBlockCue() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(AnimSignalCueEvent.class, PerfectBlockCue::onSignal);
    }

    private static void onSignal(AnimSignalCueEvent event) {
        if (event.duration() == 0 || !event.signal().equals(AnimSignalWiring.PERFECT_BLOCK)) return;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.level instanceof ClientLevel level)) return;
        ShieldFace.Face face = ShieldFace.current(event.entity());
        // lq-406c: the local blocker in first person also has the two particles drawn again over the hand pass (FlashOverHand)
        boolean own = event.entity() == mc.player && HeldFlash.gate(mc.options.getCameraType().isFirstPerson(), mc.getCameraEntity() == mc.player, mc.options.hideGui);
        // the white contact flash: the host's shield spark, called (white, alpha 1, additive, 0.7 blocks across, age 2), at the face
        ShieldSparkParticleOptions spark = new ShieldSparkParticleOptions(WardFlashMath.SPARK_COLOR, 1.0F, WardFlashMath.SPARK_SCALE, WardFlashMath.SPARK_AGE, 0, true);
        Particle sparkParticle = null;
        // createParticle skips LevelRenderer's particle-setting filter: keep "minimal" meaning no spark, as level.addParticle does for onlookers
        if (own) {
            if (mc.options.particles().get() != net.minecraft.client.ParticleStatus.MINIMAL) sparkParticle = mc.particleEngine.createParticle(spark, face.x(), face.y(), face.z(), 0.0, 0.0, 0.0);
        } else level.addParticle(spark, face.x(), face.y(), face.z(), 0.0, 0.0, 0.0);
        // the ward flash: our own quad on the face, 0.02 off it, along the normal
        Vector3f n = new Vector3f(face.nx(), face.ny(), face.nz());
        WardFlashParticle flash = new WardFlashParticle(level, face.x() + n.x * WardFlashMath.OFF_FACE, face.y() + n.y * WardFlashMath.OFF_FACE,
                face.z() + n.z * WardFlashMath.OFF_FACE, n);
        mc.particleEngine.add(flash);
        if (own) FlashOverHand.hold(sparkParticle, flash);
    }
}
