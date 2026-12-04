package dev.movingcastle.castlelib.anim;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.api.anim.AnimSignals;
import dev.movingcastle.castlelib.combat.dodge.DodgeEvent;
import dev.movingcastle.castlelib.combat.dodge.PerfectDodgeEvent;
import dev.movingcastle.castlelib.combat.hitstun.HitstunEvent;
import dev.movingcastle.castlelib.combat.poise.StaggerEvent;
import dev.movingcastle.castlelib.combat.stagger.FizzleEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * Animation batch 0 part C: the combat events become animation signals, beside today's self-only messages (they stay: they
 * gate the player's input; the signal is for drawing). Server side only (the events are posted there), lowest priority and
 * not receiving cancelled events, so a mod that cancels or edits first decides. {@code strike} is registered and never sent
 * (its timing is the wind-up mechanic, lq-344).
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class AnimSignalWiring {
    public static final ResourceLocation STAGGER = id("stagger");
    public static final ResourceLocation HITSTUN = id("hitstun");
    public static final ResourceLocation DODGE = id("dodge");
    public static final ResourceLocation PERFECT_DODGE = id("perfect_dodge");
    public static final ResourceLocation FIZZLE = id("fizzle");

    /** Duration sent for a one-shot with no natural length (perfect dodge, fizzle): the clip's own length rules. */
    public static final int ONE_SHOT_TICKS = 1;

    private AnimSignalWiring() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, path);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onStagger(StaggerEvent event) {
        AnimSignals.send(event.getTarget(), STAGGER, event.getTicks(), 0);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onHitstun(HitstunEvent event) {
        LivingEntity target = event.getTarget();
        int dir = AnimSignalMath.FRONT;
        if (event.getAttacker() != null) {
            dir = AnimSignalMath.direction(event.getAttacker().getX() - target.getX(), event.getAttacker().getZ() - target.getZ(), target.yBodyRot);
        }
        AnimSignals.send(target, HITSTUN, event.getTicks(), AnimSignalMath.hitstunArg(event.getTier().ordinal(), dir));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onDodge(DodgeEvent event) {
        LivingEntity e = event.getEntity();
        int dir = AnimSignalMath.direction(event.getDirection().x, event.getDirection().z, e.getYRot());
        AnimSignals.send(e, DODGE, event.getIframeTicks(), dir);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onPerfectDodge(PerfectDodgeEvent event) {
        AnimSignals.send(event.getEntity(), PERFECT_DODGE, ONE_SHOT_TICKS, 0);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onFizzle(FizzleEvent event) {
        AnimSignals.send(event.getCaster(), FIZZLE, ONE_SHOT_TICKS, event.getHand().ordinal());
    }
}
