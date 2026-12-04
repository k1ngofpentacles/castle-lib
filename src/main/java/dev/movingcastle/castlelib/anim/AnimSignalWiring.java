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
 * not receiving cancelled events, so a mod that cancels or edits first decides.
 *
 * <p><b>The strike signals</b> (lq-344 S3a, sent by {@code combat.strike.Strikes}; the clip lane builds against this). Both
 * arguments share one layout: <b>{@code arg = variant | side << 3}</b>, 0..15: the low 3 bits are the variant, bit 3 the side
 * (the side alternates per player with each queued strike; a miss at nothing never counts, a refusal does not advance it).
 * Variants (see {@code StrikeVariant}): 0 plain, 1 crit, 2 sprint, 3 sweep, 4 guard_break, 5 miss ({@code strike_land} only),
 * 6 smash (a mace smash; beats crit; with {@code smash_windup} 0 the blow is instant: {@code strike} with duration
 * {@link #ONE_SHOT_TICKS} and {@code strike_land} right after the vanilla attack, both arg 6 | side << 3). Args run 0..14.
 * <ul>
 *   <li>{@link #STRIKE} {@code castlelib:strike}: at the click, to the attacker's trackers only (never the attacker: its client
 *       starts its own clip), duration = the wind-up W in ticks, variant = the blow as it stands at the click (charge, state,
 *       target blocking): it picks the wind-up's look; the verdict is the landing's.</li>
 *   <li>{@link #STRIKE_LAND} {@code castlelib:strike_land} (PROVISIONAL(strike-land-signal): the design sends nothing at the
 *       landing; the clip lane's specials need to know which blow it was): at the landing, to the trackers and the attacker,
 *       duration {@link #ONE_SHOT_TICKS}, variant = what the blow was, the same side as its {@code strike}. A strike cancelled
 *       (any reason) sends no landing: the cut at the cancel already ended its clip.</li>
 *   <li>The cancel (lq-344 S3c, {@code Strikes.cancel}): a {@code castlelib:strike} entry of <b>duration 0</b> with the strike's own
 *       arg, at once, to the trackers and the attacker, for a feint, dodge, item switch, hit or stagger. The binding for that arg
 *       is resolved and its clip stopped (a release); the attacker's own client also cuts its latest own strike clip.</li>
 * </ul>
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class AnimSignalWiring {
    public static final ResourceLocation STAGGER = id("stagger");
    public static final ResourceLocation HITSTUN = id("hitstun");
    public static final ResourceLocation DODGE = id("dodge");
    public static final ResourceLocation PERFECT_DODGE = id("perfect_dodge");
    public static final ResourceLocation FIZZLE = id("fizzle");
    public static final ResourceLocation STRIKE = id("strike");
    public static final ResourceLocation STRIKE_LAND = id("strike_land");
    /**
     * lq-344 S3r (PROVISIONAL(release-signal), lane call): an item use that ended by release, sent by
     * {@code combat.use.UseReleaseSignals} to the player's trackers and delivered locally by the player's own client. Duration
     * {@link #ONE_SHOT_TICKS}; arg 0 nothing happened, 1 the item fired, 2 riptide (see {@code UseRelease}).
     */
    public static final ResourceLocation RELEASE = id("release");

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
