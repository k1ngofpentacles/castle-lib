package dev.movingcastle.castlelib.api.anim;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

/**
 * Unfrozen before Castle Lib animation 1.0: names may change.
 *
 * <p>Posted on the client game bus ({@code NeoForge.EVENT_BUS}) when a playing clip's clock crosses one of its markers,
 * for entities drawn this frame, once per frame (not again in the first-person pass). A cosmetic hook: footfall dust,
 * a sound. The event object is reused: do not keep it past the listener call. Not cancellable.
 */
public final class AnimMarkerEvent extends Event {
    private LivingEntity entity;
    private ResourceLocation clip;
    private String marker;
    private double clipTime;

    public AnimMarkerEvent() {
    }

    /** Internal: refills the reused instance. */
    public void fill(LivingEntity entity, ResourceLocation clip, String marker, double clipTime) {
        this.entity = entity;
        this.clip = clip;
        this.marker = marker;
        this.clipTime = clipTime;
    }

    public LivingEntity entity() {
        return entity;
    }

    /** The clip's id. */
    public ResourceLocation clip() {
        return clip;
    }

    /** The marker id as written in the clip (namespaced, for example {@code castlelib:contact}). */
    public String marker() {
        return marker;
    }

    /** The marker's time in the clip, ticks. */
    public double clipTime() {
        return clipTime;
    }
}
