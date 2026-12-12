package dev.movingcastle.castlelib.combat.dodge;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;
import dev.movingcastle.castlelib.combat.hitstun.HitstunRules;
import dev.movingcastle.castlelib.combat.poise.Poise;
import dev.movingcastle.castlelib.combat.poise.PoiseData;
import dev.movingcastle.castlelib.combat.stagger.StaggerNetwork;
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
     * PROVISIONAL(roll-water-depth): the water depth above the feet past which a dodge is refused (USER "No roll in water (Recommended)", 2026-12-11).
     * 0.75 blocks = the model's leg (12 px), "leg-deep": a roll in a puddle or a wade stands, one in water above the leg does not.
     */
    public static final double WATER_REFUSE_DEPTH = 0.75;

    /** Player UUID -> the first game tick the next dodge is allowed. */
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    /** Entity UUID -> opening tick of the dodge window that already gave a perfect dodge (one per window). */
    private static final Map<UUID, Long> PERFECT = new HashMap<>();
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

    /** The data file's base i-frames (this side's copy) x iframeScale, rounded, at least 1 (the same rounding as {@code CombatWindows.scaledLength}). */
    public static int iframeTicks(LivingEntity entity) {
        return Math.max(1, (int) Math.round(DodgeData.forSide(entity.level().isClientSide).iframes() * CombatHooks.iframeScale(entity)));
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
                || player.isSpectator() || player.isPassenger() || onCooldown(player) || Poise.isStaggered(player)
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
        Vec3 dir = direction(player, dx, dz);
        int ticks = iframeTicks(player);
        int cooldown = cooldownTicks(player);
        // Already scaled by iframeScale; openExact skips windowScale.
        CombatWindows.openExact(player, CombatWindows.DODGE, ticks);
        COOLDOWN.put(player.getUUID(), player.level().getGameTime() + cooldown);
        NeoForge.EVENT_BUS.post(new DodgeEvent(player, dir, ticks, noDirection(dx, dz)));
        if (player instanceof ServerPlayer sp && sp.connection != null) {
            // PROVISIONAL(dodge-roll-v1): the owner's client takes the server's scaled cooldown (physiology: today server-only)
            PacketDistributor.sendToPlayer(sp, new DodgeSync.AcceptPayload(cooldown));
        }
        return true;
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
     * Inside the i-frames, damage with an entity source is cancelled. A negated hit clears the victim's hitstun chain; one
     * negated in the first {@code perfect_dodge_ticks} (+ {@code perfect_dodge_slack}) ticks of the window is a perfect
     * dodge: the cooldown is cut to {@code perfect_dodge_cooldown} ticks from now (never lengthened), the client told,
     * {@link PerfectDodgeEvent} posted once per dodge.
     */
    @SubscribeEvent
    public static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide || !dodges(event.getSource()) || !CombatWindows.isOpen(e, CombatWindows.DODGE)) {
            return;
        }
        event.setCanceled(true);
        Poise.clearChain(e);
        HitstunRules rules = PoiseData.hitstunRules();
        long now = e.level().getGameTime();
        long opened = CombatWindows.openedAt(e, CombatWindows.DODGE);
        long elapsed = now - opened;
        if (opened < 0 || elapsed >= (long) rules.perfectDodgeTicks() + rules.perfectDodgeSlack()) {
            return;
        }
        Long done = PERFECT.get(e.getUUID());
        if (done != null && done == opened) {
            return; // one perfect dodge per window
        }
        PERFECT.put(e.getUUID(), opened);
        long ready = now + Math.max(0, rules.perfectDodgeCooldown());
        Long until = COOLDOWN.get(e.getUUID());
        if (until == null || ready < until) {
            COOLDOWN.put(e.getUUID(), ready);
        }
        if (e instanceof ServerPlayer player && player.connection != null) {
            PacketDistributor.sendToPlayer(player, new StaggerNetwork.HitstunPayload(Long.MIN_VALUE, ready));
        }
        DamageSource source = event.getSource();
        NeoForge.EVENT_BUS.post(new PerfectDodgeEvent(e, source.getEntity() != null ? source.getEntity()
                : source.getDirectEntity(), (int) elapsed));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        clearCooldown(event.getEntity());
        PERFECT.remove(event.getEntity().getUUID());
        PANIC.remove(event.getEntity().getUUID());
        LAST_STUN.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        COOLDOWN.clear();
        PERFECT.clear();
        PANIC.clear();
        LAST_STUN.clear();
    }

    /** Clears the panic memory of {@code player} (tests). */
    public static void clearPanic(Player player) {
        PANIC.remove(player.getUUID());
        LAST_STUN.remove(player.getUUID());
    }
}
