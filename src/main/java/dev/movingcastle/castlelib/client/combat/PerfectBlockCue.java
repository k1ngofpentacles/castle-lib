package dev.movingcastle.castlelib.client.combat;

import com.leclowndu93150.thaumaturge.content.particle.ShieldSparkParticleOptions;
import dev.movingcastle.castlelib.anim.AnimSignalWiring;
import dev.movingcastle.castlelib.client.anim.AnimSignalCueEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;

/**
 * lq-378 point 1 (look card F1 + P1 + S1, USER {@code docs/showcase/decisions.md:645}): on a perfect block, the host's ward flash
 * sprite sheet blooms off the blocker's shield face and a white flash sits at the contact. Both views. Everyone else, and the local
 * player in a third-person camera, get two world particles on the shield's face. The local player in a first-person camera gets no
 * particle (the own shield is drawn in the hand pass, over the world, and would hide it): {@link OwnWardFlash} draws the same flash and
 * spark in the shield item's own frame in the hand pass, right after the shield (lq-378b), on the plate face the camera sees (lq-378c);
 * it ends only when its life is up: while the camera is third person or the shield is down nothing is drawn, and if the shield view
 * returns within the flash's life the rest plays. Nothing on the HUD. Nothing per tick: it listens to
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
        if (event.entity() == mc.player && mc.options.getCameraType().isFirstPerson()) {
            // the blocker's own view: the own shield is drawn over the world, so the flash is drawn in the hand pass (OwnWardFlash)
            OwnWardFlash.start(level.getGameTime(), level.getRandom());
            return;
        }
        ShieldFace.Face face = ShieldFace.current(event.entity());
        // the white contact flash: the host's shield spark, called (white, alpha 1, additive, 0.7 blocks across, age 2), at the face
        level.addParticle(new ShieldSparkParticleOptions(WardFlashMath.SPARK_COLOR, 1.0F, WardFlashMath.SPARK_SCALE, WardFlashMath.SPARK_AGE, 0, true),
                face.x(), face.y(), face.z(), 0.0, 0.0, 0.0);
        // the ward flash: our own quad on the face, 0.02 off it, along the normal
        Vector3f n = new Vector3f(face.nx(), face.ny(), face.nz());
        mc.particleEngine.add(new WardFlashParticle(level, face.x() + n.x * WardFlashMath.OFF_FACE, face.y() + n.y * WardFlashMath.OFF_FACE,
                face.z() + n.z * WardFlashMath.OFF_FACE, n));
    }
}
