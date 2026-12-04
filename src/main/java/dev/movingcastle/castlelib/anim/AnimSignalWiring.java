package dev.movingcastle.castlelib.anim;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.api.anim.AnimSignals;
import dev.movingcastle.castlelib.combat.dodge.DodgeEvent;
import dev.movingcastle.castlelib.combat.dodge.PerfectDodgeEvent;
import dev.movingcastle.castlelib.combat.hitstun.HitstunEvent;
import dev.movingcastle.castlelib.combat.poise.StaggerEvent;
import dev.movingcastle.castlelib.combat.stagger.FizzleEvent;
import dev.movingcastle.castlelib.combat.window.CombatWindows;
import dev.movingcastle.castlelib.combat.window.PerfectBlock;
import dev.movingcastle.castlelib.combat.window.PerfectBlockEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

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
 *   <li>Mobs (lq-344 S4): a monster a {@code mob_strikes} file names sends the same {@code strike} (W = its wind-up, arg = plain or
 *       guard_break | its side << 3) and {@code strike_land}; its cancel is the same duration-0 {@code strike}. It has no own client.</li>
 *   <li>{@link #STAGGER_END}, {@link #BLOCK_HIT}, {@link #PERFECT_BLOCK} (lq-344 S4): one-shots, duration {@link #ONE_SHOT_TICKS}, arg 0,
 *       to the body and its trackers. {@link #GUARD_BROKEN} is registered and not sent: no event fires when a shield is disabled.</li>
 * </ul>
 *
 * <p><b>The dodge signal</b> (lq-375): {@code arg = direction | noDirection << 2}. {@code arg & 3} is the direction (FRONT 0, BACK 1,
 * LEFT 2, RIGHT 3) for every reader; bit 2 (value 4) is set when no direction was held (a backstep), so a backstep is 5 and a back
 * roll 1. {@link #PANIC_PRESS} {@code castlelib:panic_press}: one-shot, arg 0, at the press of a dodge during hitstun (once per stun).
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class AnimSignalWiring {
    public static final ResourceLocation STAGGER = id("stagger");
    public static final ResourceLocation HITSTUN = id("hitstun");
    public static final ResourceLocation DODGE = id("dodge");
    public static final ResourceLocation PERFECT_DODGE = id("perfect_dodge");
    /** lq-375: one-shot, arg 0: a dodge was pressed during hitstun (the panic roll's press). Own client delivers it locally; trackers get it from the server. */
    public static final ResourceLocation PANIC_PRESS = id("panic_press");
    public static final ResourceLocation FIZZLE = id("fizzle");
    /** lq-344 S4: one-shot, arg 0, at the tick a stagger runs out ({@code Poise.StaggerClock}) or is dropped by a dimension change. */
    public static final ResourceLocation STAGGER_END = id("stagger_end");
    /** lq-344 S4: one-shot, arg 0, to the defender and its trackers when a shield takes a hit that is not a perfect block. */
    public static final ResourceLocation BLOCK_HIT = id("block_hit");
    /** lq-344 S4: one-shot, arg 0, from {@link PerfectBlockEvent}. */
    public static final ResourceLocation PERFECT_BLOCK = id("perfect_block");
    /** Registered and not sent: no event fires when a shield is disabled (see the S4 notes). */
    public static final ResourceLocation GUARD_BROKEN = id("guard_broken");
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
        AnimSignals.send(e, DODGE, event.getIframeTicks(), event.isBackstep() ? dir | dev.movingcastle.castlelib.combat.dodge.Dodge.BACKSTEP_BIT : dir);
    }

    /**
     * lq-375: {@code panic_press}, to the trackers only (the pressing client delivered it locally at the press): a dodge was pressed
     * during hitstun. One-shot, arg 0. Called by {@code Dodge.panicPress}.
     */
    public static void panicPress(LivingEntity entity) {
        AnimSignals.sendToTrackers(entity, PANIC_PRESS, ONE_SHOT_TICKS, 0);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onPerfectDodge(PerfectDodgeEvent event) {
        AnimSignals.send(event.getEntity(), PERFECT_DODGE, ONE_SHOT_TICKS, 0);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onFizzle(FizzleEvent event) {
        AnimSignals.send(event.getCaster(), FIZZLE, ONE_SHOT_TICKS, event.getHand().ordinal());
    }

    /**
     * lq-344 S4: {@code stagger_end}, called by {@code Poise} when a stagger ends (its clock found the entity no longer staggered)
     * or is dropped by a dimension change. One-shot, arg 0, to the body and its trackers.
     */
    public static void staggerEnded(LivingEntity entity) {
        AnimSignals.send(entity, STAGGER_END, ONE_SHOT_TICKS, 0);
    }

    /**
     * lq-344 S4: a shield takes a hit. At LOW, before {@code PerfectBlock.blocked} (LOWEST) uses the window up: a hit that lands inside
     * the open perfect-block window is a perfect block (its own signal, below), not a block hit. Both are one-shots, arg 0.
     */
    @SubscribeEvent(priority = EventPriority.LOW, receiveCanceled = false)
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        LivingEntity defender = event.getEntity();
        if (!event.getBlocked() || defender.level().isClientSide() || CombatWindows.isOpen(defender, PerfectBlock.KIND)) {
            return;
        }
        AnimSignals.send(defender, BLOCK_HIT, ONE_SHOT_TICKS, 0);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = false)
    public static void onPerfectBlock(PerfectBlockEvent event) {
        AnimSignals.send(event.defender(), PERFECT_BLOCK, ONE_SHOT_TICKS, 0);
    }
}
