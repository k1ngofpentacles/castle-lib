package dev.movingcastle.castlelib.combat.dodge;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.poise.Poise;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import dev.movingcastle.castlelib.combat.window.CombatWindows;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Dodge with i-frames, server half (docs/design/castle-lib-combat.md section 5). The client moves itself and sends
 * {@link DodgeRequest}; {@link #handle} checks it, opens {@link CombatWindows#DODGE}, stamps the cooldown and posts
 * {@link DodgeEvent}. While the window is open, damage with an entity source is cancelled (any living entity, so a mob given
 * the window by another mod also dodges). Nothing ticks: the cooldown map holds expiry game ticks, read lazily.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class Dodge {
    // PROVISIONAL(dodge-roll-v1): the impulse (DODGE_SPEED 0.6) and the hop (DODGE_HOP 0.1) are gone: the roll's travel table moves the player (RollDrive).
    // The two numbers below are the FALLBACK of data/castlelib/castlelib/dodge.json (DodgeData): the file's values are the ones in use.
    /** Fallback base cooldown in ticks, x {@link CombatHooks#cooldownScale} (GUESS, card C-1; the data file's {@code cooldown} replaces it). */
    public static final int DODGE_COOLDOWN = 20;
    /** Fallback base i-frame ticks, x {@link CombatHooks#iframeScale} (GUESS, card C-1; the data file's {@code iframes} replaces it). */
    public static final int IFRAME_TICKS = 7; // USER 2026-12-11 "I want to speed up the roll slightly and increase the i frames to 7 ticks"
    /**
     * PROVISIONAL(dodge-iframes-late): fallback ticks from the server's accept to the first i-frame tick (the data file's {@code iframes_delay} replaces it).
     * USER 2026-12-11 "the 7 i frames should be from near the end of the windup, so late dodges can still be punished, about .25-.33s after the button
     * press", card answer "Tick 5, 0.25 s (Recommended)". The window is open on accept+5 .. accept+11 at the base 7. Only the LENGTH is scaled by the
     * physiology and skill hooks ({@link #iframeTicks}); the delay never is (at scale 0.4 the window is round(2.8) = 3 ticks, open on accept+5 .. accept+7).
     */
    public static final int IFRAME_DELAY_TICKS = 5;
    /**
     * PROVISIONAL(backstep-v2-window) (the user's rule for the old step, "A third of it, like the roll", applied to the quick jump's 12 ticks by the combat design
     * session, not the user's number): the backward dodge's own window, the FALLBACK of dodge.json's {@code back} object: iframes 4 after a delay of 2, open on
     * accept+2 .. accept+5 (docs/design/backstep-v2-quick-jump.json window). The old step's 8 after 3 (backstep-v1) is retired with it. No perfect-dodge reward.
     */
    public static final int BACKSTEP_IFRAME_TICKS = 4, BACKSTEP_IFRAME_DELAY_TICKS = 2;
    /**
     * PROVISIONAL(roll-water-depth): the water depth above the feet past which a dodge is refused (USER "No roll in water (Recommended)", 2026-12-11).
     * 0.75 blocks = the model's leg (12 px), "leg-deep": a roll in a puddle or a wade stands, one in water above the leg does not.
     */
    public static final double WATER_REFUSE_DEPTH = 0.75;

    /** Player UUID -> the first game tick the next dodge is allowed. */
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    /** lq-375: player UUID -> the {@code Poise.stunnedUntil} value of the stun whose panic press was already signalled. */
    private static final Map<UUID, Long> PANIC = new HashMap<>();
    /** lq-375: player UUID -> the end tick of the player's latest hitstun. */
    private static final Map<UUID, Long> LAST_STUN = new HashMap<>();

    private Dodge() {
    }

    /** The data file's base cooldown (this side's copy) x cooldownScale, rounded, at least 1. */
    public static int cooldownTicks(LivingEntity entity) {
        return Math.max(1, (int) Math.round(DodgeData.forSide(entity.level().isClientSide).cooldown() * CombatHooks.cooldownScale(entity)));
    }

    /**
     * PROVISIONAL(roll-next-at-feet-down) (USER 2026-12-11): the cooldown a dodge of direction {@code dirCode} stamps: 0 when its clip carries the recovery
     * marker (the rolling gate T alone decides when the next one may start; the physiology and skill scales do not touch T), else {@link #cooldownTicks}
     * (the fallback for a dodge clip without a marker, roll_back until it is rebuilt).
     */
    public static int cooldownFor(LivingEntity entity, int dirCode) {
        return RollGate.hasMarker(dirCode) ? 0 : cooldownTicks(entity);
    }

    /** The data file's base i-frames (this side's copy) x iframeScale, rounded, at least 1 (the same rounding as {@code CombatWindows.scaledLength}). */
    public static int iframeTicks(LivingEntity entity) {
        return Math.max(1, (int) Math.round(DodgeData.forSide(entity.level().isClientSide).iframes() * CombatHooks.iframeScale(entity)));
    }

    /** PROVISIONAL(backstep-v2-window): as {@link #iframeTicks(LivingEntity)} for the dodge of direction code {@code dirCode} (the backward dodge has its own base length). */
    public static int iframeTicks(LivingEntity entity, int dirCode) {
        return Math.max(1, (int) Math.round(DodgeData.forSide(entity.level().isClientSide).iframesFor(dirCode) * CombatHooks.iframeScale(entity)));
    }

    /**
     * PROVISIONAL(roll-water-depth): true when {@code entity} is swimming, under water, or has more than {@link #WATER_REFUSE_DEPTH} of water above its feet.
     * The test is the fluid depth above the feet ({@code Entity.getFluidHeight}, updated every tick on both sides) and not {@code isInWater()}: that is true
     * for any wet foot, a puddle or a one-eighth layer, and a roll there is fine. Lava is not tested (the user's card named water). The server's test of
     * {@link #handle} and the client's key use this one.
     */
    @SuppressWarnings("deprecation")
    public static boolean waterRefuses(LivingEntity entity) {
        return entity.isSwimming() || entity.isUnderWater() || entity.getFluidHeight(net.minecraft.tags.FluidTags.WATER) > WATER_REFUSE_DEPTH;
    }

    /** The data file's i-frame delay (this side's copy), never scaled. */
    public static int iframeDelayTicks(LivingEntity entity) {
        return DodgeData.forSide(entity.level().isClientSide).iframesDelay();
    }

    /** PROVISIONAL(backstep-v2-window): the i-frame delay of the dodge of direction code {@code dirCode} (this side's copy), never scaled. */
    public static int iframeDelayTicks(LivingEntity entity, int dirCode) {
        return DodgeData.forSide(entity.level().isClientSide).delayFor(dirCode);
    }

    /** Whether {@code player} is on dodge cooldown now (an entry that ran out is dropped here). */
    public static boolean onCooldown(LivingEntity player) {
        if (COOLDOWN.isEmpty()) {
            return false;
        }
        Long until = COOLDOWN.get(player.getUUID());
        if (until == null) {
            return false;
        }
        if (player.level().getGameTime() >= until) {
            COOLDOWN.remove(player.getUUID());
            return false;
        }
        return true;
    }

    /** Clears the cooldown of {@code player} (tests and later callers). */
    public static void clearCooldown(LivingEntity player) {
        if (!COOLDOWN.isEmpty()) {
            COOLDOWN.remove(player.getUUID());
        }
    }

    /**
     * Server handler for a dodge request (server main thread). Returns true when the dodge is accepted: the window is open,
     * the cooldown stamped and {@link DodgeEvent} posted. Rejects: client level, dead, spectator, riding, on cooldown,
     * staggered. The server does not move the player. A rejection sends nothing back (a later step may sync the cooldown).
     */
    public static boolean handle(Player player, double dx, double dz) {
        if (player == null || player.level().isClientSide || !player.isAlive() || player.isDeadOrDying()
                || player.isSpectator() || player.isPassenger() || RollGate.isRolling(player) || onCooldown(player) || Poise.isStaggered(player)
                || stunnedBeyondSlack(player)) {
            return false;
        }
        // lq-266: a crafted NaN or infinite request is refused outright; zero stays the client's buffered panic roll
        if (!Double.isFinite(dx) || !Double.isFinite(dz)) {
            return false;
        }
        if (waterRefuses(player)) {
            return false; // PROVISIONAL(roll-water-depth): no roll in water; a refusal costs no cooldown, no window and no effort (the event is not posted)
        }
        // USER card 2026-12-11 "Dodge interrupts it": an accepted dodge ends any item use in progress (eat, drink, bow, cast, raised shield) through vanilla's
        // stopUsingItem, never releaseUsingItem: no arrow, no cast, no food eaten (StaggerGates.dropUse). A refusal above leaves the use running.
        dev.movingcastle.castlelib.combat.stagger.StaggerGates.dropUse(player);
        Vec3 dir = direction(player, dx, dz);
        // PROVISIONAL(backstep-v2-window): the direction is known before the window opens: the backward dodge (the backstep) has its own length and delay
        int dirCode = signalArg(player, dx, dz) & 3;
        int ticks = iframeTicks(player, dirCode);
        int cooldown = cooldownFor(player, dirCode);
        // PROVISIONAL(dodge-iframes-late): the window opens iframes_delay ticks after this accept and lasts the scaled i-frames (already scaled by
        // iframeScale; openExactDelayed skips windowScale). The delay is not scaled. A hit that lands before it is taken as on any other tick.
        CombatWindows.openExactDelayed(player, CombatWindows.DODGE, iframeDelayTicks(player, dirCode), ticks);
        long now = player.level().getGameTime();
        if (cooldown > 0) {
            COOLDOWN.put(player.getUUID(), now + cooldown); // only a dodge clip without a recovery marker (roll_back); the others: T alone
        }
        // PROVISIONAL(roll-no-cut-before-feet-down): the one rolling state, this accept tick + the roll clip's recovery marker; the owner is told
        long rollUntil = RollGate.begin(player, now, dirCode);
        NeoForge.EVENT_BUS.post(new DodgeEvent(player, dir, ticks, noDirection(dx, dz)));
        if (player instanceof ServerPlayer sp && sp.connection != null) {
            // PROVISIONAL(dodge-roll-v1): the owner's client takes the server's scaled cooldown (physiology: today server-only)
            PacketDistributor.sendToPlayer(sp, new DodgeSync.AcceptPayload(cooldown, rollUntil));
        }
        return true;
    }

    /**
     * PROVISIONAL(backstep-v2-window): the server half of the backstep's yield. The owner's client yielded (movement or a blow after the feet-down marker) and stopped its own clip; when
     * the player's backstep is running and past the marker ({@link RollGate#takeYield}) the trackers get a release of the {@code dodge} signal with the backstep's argument, which
     * stops the clip on their clients. Returns true when sent. Anything else is ignored.
     */
    public static boolean backstepYield(Player player) {
        if (player == null || player.level().isClientSide || !player.isAlive() || !RollGate.takeYield(player, player.level().getGameTime())) {
            return false;
        }
        return dev.movingcastle.castlelib.anim.AnimSignalNet.cancelToTrackers(player, dev.movingcastle.castlelib.anim.AnimSignalWiring.DODGE, 1);
    }

    /** lq-375: whether a request names no direction (the client held none): the backstep. Same epsilon as {@link #direction}. */
    public static boolean noDirection(double dx, double dz) {
        double len = Math.sqrt(dx * dx + dz * dz);
        return !(Double.isFinite(len) && len > 1.0E-4);
    }

    /** lq-375: bit 2 of the {@code dodge} signal argument: no direction held (a backstep); {@code arg & 3} stays the direction. */
    public static final int BACKSTEP_BIT = 4;

    /**
     * lq-375: the server half of the panic press. The client buffered a dodge press during hitstun and sent
     * {@code castlelib:panic_press} once for that stun. When the player is stunned now, or the stun ended no more than
     * {@code dodge_stun_slack} ticks ago, and this stun has not been signalled yet, {@code panic_press} goes to the trackers only (the
     * own client delivered it at the press). Anything else is ignored and nothing is sent back.
     */
    public static boolean panicPress(Player player) {
        if (player == null || player.level().isClientSide || !player.isAlive()) {
            return false;
        }
        long now = player.level().getGameTime();
        long stun = Poise.stunnedUntil(player);
        if (stun == Long.MIN_VALUE) {
            Long last = LAST_STUN.get(player.getUUID());
            if (last == null || now > last + PoiseData.hitstunRules().dodgeStunSlack()) {
                return false;
            }
            stun = last;
        }
        Long done = PANIC.get(player.getUUID());
        if (done != null && done == stun) {
            return false; // one panic press per stun
        }
        PANIC.put(player.getUUID(), stun);
        dev.movingcastle.castlelib.anim.AnimSignalWiring.panicPress(player);
        return true;
    }

    /** Remembers the end of each player's latest hitstun, for {@link #panicPress} (a press that arrives just after the stun ended). */
    @SubscribeEvent
    public static void onHitstun(dev.movingcastle.castlelib.combat.hitstun.HitstunEvent event) {
        if (event.getTarget() instanceof Player p && !p.level().isClientSide) {
            long until = Poise.stunnedUntil(p);
            if (until != Long.MIN_VALUE) {
                LAST_STUN.put(p.getUUID(), until);
            }
        }
    }

    /**
     * The argument of the {@code castlelib:dodge} signal for a request (dx, dz) from {@code entity}: the direction code of the request
     * against the entity's yaw, as {@code AnimSignalWiring.onDodge} sends it. Shared with the player's own client, which delivers the
     * signal locally at the key press. The duration is {@link #iframeTicks}.
     */
    public static int signalArg(LivingEntity entity, double dx, double dz) {
        Vec3 dir = direction(entity, dx, dz);
        int code = dev.movingcastle.castlelib.anim.AnimSignalMath.direction(dir.x, dir.z, entity.getYRot());
        return noDirection(dx, dz) ? code | BACKSTEP_BIT : code;
    }

    /** The request's direction as a horizontal unit vector; backwards from the player's facing when it is unusable. */
    public static Vec3 direction(LivingEntity entity, double dx, double dz) {
        double len = Math.sqrt(dx * dx + dz * dz);
        if (Double.isFinite(len) && len > 1.0E-4) {
            return new Vec3(dx / len, 0.0, dz / len);
        }
        float yaw = entity.getYRot() * Mth.DEG_TO_RAD;
        // facing is (-sin, cos); backwards is the opposite
        return new Vec3(Mth.sin(yaw), 0.0, -Mth.cos(yaw));
    }

    /** Whether the i-frames stop {@code source}: an entity source that does not bypass invulnerability. */
    public static boolean dodges(DamageSource source) {
        return (source.getEntity() != null || source.getDirectEntity() != null)
                && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    /**
     * In hitstun with more than {@code dodge_stun_slack} ticks left (H-3: no tech out of hitstun; the client buffers the
     * roll and sends it on the tick the stun ends, so the slack only covers clock and latency drift).
     */
    static boolean stunnedBeyondSlack(LivingEntity entity) {
        long until = Poise.stunnedUntil(entity);
        return until != Long.MIN_VALUE
                && entity.level().getGameTime() < until - PoiseData.hitstunRules().dodgeStunSlack();
    }

    /**
     * Inside the i-frames, damage with an entity source is cancelled and the victim's hitstun chain cleared. USER 2026-12-11: no perfect dodge, the
     * reward for a good dodge is not taking damage (the cooldown cut, the signal and {@code PerfectDodgeEvent} are gone). A hit before the window
     * opens ({@link CombatWindows#openExactDelayed}) or after it closes is not cancelled here: it lands as on any other tick.
     */
    @SubscribeEvent
    public static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide || !dodges(event.getSource()) || !CombatWindows.isOpen(e, CombatWindows.DODGE)) {
            return;
        }
        event.setCanceled(true);
        Poise.clearChain(e);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        clearCooldown(event.getEntity());
        RollGate.forget(event.getEntity());
        PANIC.remove(event.getEntity().getUUID());
        LAST_STUN.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        COOLDOWN.clear();
        RollGate.clearAll();
        PANIC.clear();
        LAST_STUN.clear();
    }

    /** Clears the panic memory of {@code player} (tests). */
    public static void clearPanic(Player player) {
        PANIC.remove(player.getUUID());
        LAST_STUN.remove(player.getUUID());
    }
}
