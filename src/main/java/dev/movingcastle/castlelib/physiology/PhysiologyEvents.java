package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.dodge.DodgeEvent;
import dev.movingcastle.castlelib.combat.hitstun.HitTier;
import dev.movingcastle.castlelib.combat.moveset.Moveset;
import dev.movingcastle.castlelib.combat.moveset.Movesets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import java.util.OptionalInt;

import net.minecraft.core.BlockPos;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerWakeUpEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The body's event feed (build note "Reads and writes"): effort on the swing, dodge and shield block events, the fight flag
 * on hits against living hostiles, sleep, death, login and logout. No tick listener here (the due clock is
 * {@link BodyClock}).
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class PhysiologyEvents {
    private PhysiologyEvents() {
    }

    /** The reserve cost of a swing with {@code stack}: the moveset's {@code reserve_cost}, else its tier's default. */
    public static double swingCost(ItemStack stack) {
        return Movesets.forItem(stack).map(m -> m.reserveCost().orElseGet(() -> tierCost(m.tier().orElse(null))))
                .orElse(COST_SWING);
    }

    /** The moveset's {@code strain_share}, 1 without one. */
    public static double strainShare(ItemStack stack) {
        return Movesets.forItem(stack).map(Moveset::strainShare).orElse(1.0);
    }

    /** Default swing cost per hit tier (the moveset classes); {@link PhysiologyTuning#COST_SWING} without a tier. */
    public static double tierCost(HitTier tier) {
        if (tier == null) {
            return COST_SWING;
        }
        return switch (tier) {
            case LIGHT -> COST_SWING_LIGHT;
            case MEDIUM -> COST_SWING;
            case HEAVY -> COST_SWING_HEAVY;
            case BREAK -> COST_SWING_BREAK;
            case TICK -> COST_SWING_TICK;
        };
    }

    private static boolean hostile(Entity e) {
        return e instanceof LivingEntity living && e instanceof Enemy && living.isAlive();
    }

    /** A swing (§3.2 rule 2); against a living hostile it also starts or extends the fight. LOW: after cancellations. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onAttack(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !Physiology.applies(player)) {
            return;
        }
        // PROVISIONAL(physiology-cost-after-hit): the hit's damage scale is read before this swing's cost is spent
        dev.movingcastle.castlelib.combat.CombatHooks.notePreSwingScale(player);
        if (hostile(event.getTarget())) {
            Respike.engage(player, event.getTarget(), Respike.Kind.DEALT);
        }
        ItemStack stack = player.getMainHandItem();
        Body.spend(player, swingCost(stack), strainShare(stack));
    }

    @SubscribeEvent
    public static void onDodge(DodgeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && Physiology.applies(player)) {
            Body.spend(player, COST_DODGE, 1.0);
        }
    }

    /**
     * A shield block, perfect or not, costs {@link PhysiologyTuning#COST_BLOCK} once (a perfect block is a block: the
     * {@code PerfectBlockEvent} fired inside the same block is not charged again).
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        if (!event.getBlocked() || !(event.getEntity() instanceof ServerPlayer player) || !Physiology.applies(player)) {
            return;
        }
        // the fight and the surge: Respike.onShieldBlock
        Body.spend(player, COST_BLOCK, 1.0);
    }

    /**
     * Damage the player deals to a qualified threat by other means than a swing (projectiles, spells) is a threat event
     * (part 2b: the fight is the threat set's; hits taken are {@link Respike#onIncomingDamage}).
     */
    @SubscribeEvent
    public static void onDamagePost(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        Entity source = event.getSource().getEntity();
        if (source instanceof ServerPlayer player && hostile(target) && Physiology.applies(player)
                && event.getSource().getDirectEntity() != player) {
            // a direct swing already counted in onAttack
            Respike.engage(player, target, Respike.Kind.DEALT);
        }
    }

    /** Sleep allowed (no problem left at LOWEST): the bed stamp. 1.21.1 has no separate "sleep started" event. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCanSleep(CanPlayerSleepEvent event) {
        if (event.getProblem() == null) {
            Body.toBed(event.getEntity(), event.getPos());
        }
    }

    @SubscribeEvent
    public static void onWake(PlayerWakeUpEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Body.wake(player, sleepQuality(player));
        }
    }

    /**
     * Sleep Quality's night score as a multiplier on the asleep rates (§7.2b, USER SQ-1; {@link BodyMath#sleepQualityMultiplier}),
     * read once at waking from the bed position written at bed (else the sleeping position, still set when this event
     * fires). 1.0 when the mod is absent, there was no bed stamp, or the reflection fails (one WARN).
     */
    static double sleepQuality(ServerPlayer player) {
        if (!Physiology.applies(player)) {
            return 1.0;
        }
        BodyData d = Body.data(player);
        if (d.bedDayTime < 0) {
            return 1.0;
        }
        BlockPos bed = d.bedPos != null ? d.bedPos : player.getSleepingPos().orElse(null);
        OptionalInt score = SleepQualityScore.score(player, bed);
        return score.isPresent() ? BodyMath.sleepQualityMultiplier(score.getAsInt()) : 1.0;
    }

    /** LOWEST: after NeoForge copied the attachment (copyOnDeath); only the soul fields stay. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClone(PlayerEvent.Clone event) {
        if (event.isWasDeath() && event.getOriginal() instanceof ServerPlayer original
                && event.getEntity() instanceof ServerPlayer fresh) {
            Body.afterDeath(original, fresh);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && Physiology.applies(player)) {
            player.getData(Body.BODY).lastBand = -1;
            Physiology.afterWrite(player);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Body.login(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Body.logout(player);
            BodyClock.drop(player.getUUID());
            ThreatSet.forget(player.getUUID());
        }
    }

    /** A new watcher hears a non-fresh band at once. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && event.getEntity() instanceof ServerPlayer watcher
                && Physiology.applies(target) && Physiology.syncs(watcher)) {
            BodyData d = target.getData(Body.BODY);
            int last = d.lastBand;
            if (last > 0) {
                PacketDistributor.sendToPlayer(watcher, new BodyBandPayload(target.getId(), (byte) last));
            }
            if (d.lastConsume > 0) {
                PacketDistributor.sendToPlayer(watcher,
                        new ConsumeBandPayload(target.getId(), (byte) d.lastConsume, d.lastConsumeUntil));
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        BodyClock.clear();
        dev.movingcastle.castlelib.physiology.modifier.BodyStats.clear();
    }
}
