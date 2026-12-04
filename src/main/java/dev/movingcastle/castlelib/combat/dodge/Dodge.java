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
    /** Horizontal impulse, blocks/tick (GUESS, card C-1). Applied by the client only. */
    public static final double DODGE_SPEED = 0.6;
    /** Small vertical hop, blocks/tick (GUESS, card C-1). Applied by the client only. */
    public static final double DODGE_HOP = 0.1;
    /** Base cooldown in ticks, x {@link CombatHooks#cooldownScale} (GUESS, card C-1). */
    public static final int DODGE_COOLDOWN = 20;
    /** Base i-frame ticks, x {@link CombatHooks#iframeScale} (GUESS, card C-1). */
    public static final int IFRAME_TICKS = 6;

    /** Player UUID -> the first game tick the next dodge is allowed. */
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    /** Entity UUID -> opening tick of the dodge window that already gave a perfect dodge (one per window). */
    private static final Map<UUID, Long> PERFECT = new HashMap<>();

    private Dodge() {
    }

    /** {@link #DODGE_COOLDOWN} x cooldownScale, rounded, at least 1. */
    public static int cooldownTicks(LivingEntity entity) {
        return Math.max(1, (int) Math.round(DODGE_COOLDOWN * CombatHooks.cooldownScale(entity)));
    }

    /** {@link #IFRAME_TICKS} x iframeScale, rounded, at least 1 (the same rounding as {@code CombatWindows.scaledLength}). */
    public static int iframeTicks(LivingEntity entity) {
        return Math.max(1, (int) Math.round(IFRAME_TICKS * CombatHooks.iframeScale(entity)));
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
        Vec3 dir = direction(player, dx, dz);
        int ticks = iframeTicks(player);
        // Already scaled by iframeScale; openExact skips windowScale.
        CombatWindows.openExact(player, CombatWindows.DODGE, ticks);
        COOLDOWN.put(player.getUUID(), player.level().getGameTime() + cooldownTicks(player));
        NeoForge.EVENT_BUS.post(new DodgeEvent(player, dir, ticks));
        return true;
    }

    /**
     * The argument of the {@code castlelib:dodge} signal for a request (dx, dz) from {@code entity}: the direction code of the request
     * against the entity's yaw, as {@code AnimSignalWiring.onDodge} sends it. Shared with the player's own client, which delivers the
     * signal locally at the key press. The duration is {@link #iframeTicks}.
     */
    public static int signalArg(LivingEntity entity, double dx, double dz) {
        Vec3 dir = direction(entity, dx, dz);
        return dev.movingcastle.castlelib.anim.AnimSignalMath.direction(dir.x, dir.z, entity.getYRot());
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
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        COOLDOWN.clear();
        PERFECT.clear();
    }
}
