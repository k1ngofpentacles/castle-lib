package dev.movingcastle.castlelib.client.anim;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.Event;

import javax.annotation.Nullable;

/**
 * Client side, game bus (lq-378): Castle Lib's hook for signal cues. Posted once for every anim signal this client delivers
 * (a few per hit; never per tick), after the binding row was resolved. A cue mod listens, filters on {@link #signal()} and spawns
 * its particle or sound; nothing here draws anything. Not cancellable. {@link #duration()} is 0 for a release.
 *
 * <p>{@code firstPerson} is true when the entity is the own player in the first person camera. {@code clip} is the clip that
 * started, or null (no binding row, a release, or the clip was refused).
 */
public final class AnimSignalCueEvent extends Event {
    private final LivingEntity entity;
    private final ResourceLocation signal;
    private final int arg;
    private final long start;
    private final int duration;
    private final boolean firstPerson;
    @Nullable
    private final ResourceLocation clip;

    public AnimSignalCueEvent(LivingEntity entity, ResourceLocation signal, int arg, long start, int duration, boolean firstPerson,
                              @Nullable ResourceLocation clip) {
        this.entity = entity;
        this.signal = signal;
        this.arg = arg;
        this.start = start;
        this.duration = duration;
        this.firstPerson = firstPerson;
        this.clip = clip;
    }

    public LivingEntity entity() {
        return entity;
    }

    public ResourceLocation signal() {
        return signal;
    }

    public int arg() {
        return arg;
    }

    /** The level game tick the server started the signal on. */
    public long start() {
        return start;
    }

    public int duration() {
        return duration;
    }

    public boolean firstPerson() {
        return firstPerson;
    }

    @Nullable
    public ResourceLocation clip() {
        return clip;
    }
}
