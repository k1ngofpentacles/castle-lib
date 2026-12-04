package dev.movingcastle.castlelib.api.anim;

import dev.movingcastle.castlelib.client.anim.AnimPlayer;
import dev.movingcastle.castlelib.rig.anim.AnimMask;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Unfrozen before Castle Lib animation 1.0: names may change.
 *
 * <p>Plays clips on an entity, on the client. A clip is a {@code assets/<ns>/rig/clips/<path>.json} file (id
 * {@code <ns>:<path>}), a code clip registered with {@code AnimClips.register}, or a pose file of that id (a one-key clip).
 * The call from a server (a level that is not the client's) does nothing and logs one WARN. Client render thread only.
 *
 * <p>Times are ticks. A clip in the {@code tell} layer cannot be played here (only a server signal starts one, plus
 * {@link #predictTell} for the local player's own dodge): the call is refused with one WARN. Inside a layer the latest start
 * wins per joint group; a polite mod asks {@link #isBusy} first and declines to start.
 */
public final class Anim {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    private static boolean warnedServer;

    private Anim() {
    }

    private static boolean client(LivingEntity entity) {
        if (entity.level().isClientSide()) return true;
        if (!warnedServer) {
            warnedServer = true;
            LOGGER.warn("[castlelib] Anim is client side: the call from a server level was ignored (animation is never driven per tick on the server)");
        }
        return false;
    }

    /** Plays the clip from its start. Returns false when it was refused (unknown clip, tell layer, gate). */
    public static boolean play(LivingEntity entity, ResourceLocation clipId) {
        return play(entity, clipId, 0);
    }

    /** Plays the clip from {@code startTicks} into it (speed 1). */
    public static boolean play(LivingEntity entity, ResourceLocation clipId, double startTicks) {
        return client(entity) && AnimPlayer.start(entity, clipId, startTicks, false, false, false);
    }

    /** Plays the clip and holds its last pose until {@link #stop} (the clip does not end by itself). */
    public static boolean hold(LivingEntity entity, ResourceLocation clipId) {
        return client(entity) && AnimPlayer.start(entity, clipId, 0, false, false, true);
    }

    /** Fades out every playback of the clip (its blend out, at least the group's floor). */
    public static void stop(LivingEntity entity, ResourceLocation clipId) {
        if (client(entity)) AnimPlayer.stop(entity, clipId);
    }

    /** Fades out every playback in the layer. */
    public static void stopLayer(LivingEntity entity, AnimLayer layer) {
        if (client(entity)) AnimPlayer.stopLayer(entity, layer.layer());
    }

    /** True when a playback in the layer holds a joint group of the mask and is not winding down. */
    public static boolean isBusy(LivingEntity entity, AnimLayer layer, AnimMask mask) {
        return client(entity) && AnimPlayer.isBusy(entity, layer.layer(), mask);
    }

    /** True while the clip plays or fades out on the entity. */
    public static boolean isPlaying(LivingEntity entity, ResourceLocation clipId) {
        return client(entity) && AnimPlayer.isPlaying(entity, clipId);
    }

    /** Freezes the playing clip at {@code clipTick} until scrubbed elsewhere or stopped. */
    public static void scrub(LivingEntity entity, ResourceLocation clipId, double clipTick) {
        if (client(entity)) AnimPlayer.scrub(entity, clipId, clipTick);
    }

    /** The local player's own predicted tell (the dodge): refused for any other entity. */
    public static boolean predictTell(LivingEntity localPlayer, ResourceLocation clipId) {
        return client(localPlayer) && AnimPlayer.start(localPlayer, clipId, 0, false, true, false);
    }
}
