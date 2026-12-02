package dev.movingcastle.castlelib.physiology;

import static dev.movingcastle.castlelib.physiology.PhysiologyTuning.*;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.window.PerfectBlockEvent;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * The re-spike (design §5.2, card B2g option 1; part 2b). Triggers are engagement only (rule 1): a qualified threat's hit
 * taken, blocked or parried, a new target on the player within 24 blocks, or a boss phase ({@link #bossPhase}, for other
 * mods). A qualified threat (rule 2) is a living {@link Enemy}, not a player, not owned, not on the player's team, with
 * threat weight T at least 0.25. A surge is {@code 0.35 x T x 0.6^n} (rule 3, n = surges in the last 10 min from the ring of
 * 4), at most one per 20 s, never above the fight's first onset, at most 0.6 gained by re-spikes in a rolling 10 min (0.9
 * for a boss phase), and adds 0.10 strain (rules 4-5). Event-fed: no tick work outside {@link ThreatSet}'s 2 Hz read.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class Respike {
    /** {@code castlelib:physiology/elite}: T = 1. */
    public static final TagKey<EntityType<?>> ELITE = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "physiology/elite"));
    /** {@code castlelib:physiology/boss}: T = 1. */
    public static final TagKey<EntityType<?>> BOSS = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "physiology/boss"));

    /** Per entity type: max health x attack damage (base values), or -1 for the elite and boss tags. Cleared on tag reload. */
    private static final Map<EntityType<?>, Double> POWER = new ConcurrentHashMap<>();
    private static final double EPS = 1e-9;

    /** What engaged the player. */
    enum Kind {
        HIT, BLOCK, TARGET, BOSS,
        /** The player hit a qualified threat: a threat event (keeps the fight on), never a surge. */
        DEALT
    }

    private Respike() {
    }

    // ---- threat weight and qualification (rule 2) ----

    private static double base(LivingEntity e, Holder<Attribute> a) {
        return e.getAttributes().hasAttribute(a) ? e.getAttributeBaseValue(a) : a.value().getDefaultValue();
    }

    private static double current(LivingEntity e, Holder<Attribute> a) {
        return e.getAttributes().hasAttribute(a) ? e.getAttributeValue(a) : a.value().getDefaultValue();
    }

    /**
     * The type's power: max health x attack damage from the first instance seen (base values; a type with no attack
     * attribute uses the attribute's default, 2), cached per type; -1 for the elite and boss tags.
     */
    static double power(LivingEntity e) {
        return POWER.computeIfAbsent(e.getType(), t -> t.is(ELITE) || t.is(BOSS) ? -1.0
                : base(e, Attributes.MAX_HEALTH) * base(e, Attributes.ATTACK_DAMAGE));
    }

    /**
     * Threat weight T (rule 2): the type's power over the player's (max health at least 20 x attack damage at least 1, as
     * the attributes read now), at most 1; the elite and boss tags give 1.
     */
    public static double weight(ServerPlayer player, LivingEntity e) {
        double p = power(e);
        if (p < 0) {
            return 1.0;
        }
        double own = Math.max(THREAT_PLAYER_HEALTH, current(player, Attributes.MAX_HEALTH))
                * Math.max(THREAT_PLAYER_ATTACK, current(player, Attributes.ATTACK_DAMAGE));
        return Math.min(1.0, p / own);
    }

    /**
     * A qualified threat to {@code player} (rule 2): a living hostile, not a player (no PvP flag exists, so players never
     * qualify), not owned (tamed), not on the player's team, T at least 0.25.
     */
    public static boolean qualified(ServerPlayer player, Entity e) {
        if (!(e instanceof LivingEntity living) || !(e instanceof Enemy) || e instanceof Player || !living.isAlive()
                || e == player) {
            return false;
        }
        if (e instanceof OwnableEntity owned && owned.getOwnerUUID() != null) {
            return false;
        }
        if (e.isAlliedTo(player)) {
            return false;
        }
        return weight(player, living) >= THREAT_MIN;
    }

    // ---- engagement ----

    /**
     * A hit taken (rule 1): the causing entity, when it is a qualified threat; never own damage, fall, or environment damage
     * incl. environment fire (no causing entity; a mob's fire attack counts). Returns the adrenaline gained.
     */
    static double hitTaken(ServerPlayer player, DamageSource source) {
        Entity attacker = source.getEntity();
        // environment fire has no causing entity (attacker == null); a mob's fire attack (a blaze's fireball) is engagement
        if (attacker == null || attacker == player || source.is(DamageTypeTags.IS_FALL)) {
            return 0.0;
        }
        return engage(player, attacker, Kind.HIT);
    }

    /**
     * {@code threat} engaged {@code player}: a threat event (tracked, the fight on for 20 s more) and, but for
     * {@link Kind#DEALT}, a surge try. Returns the adrenaline gained.
     */
    static double engage(ServerPlayer player, Entity threat, Kind kind) {
        if (!Physiology.applies(player) || !qualified(player, threat)) {
            return 0.0;
        }
        LivingEntity living = (LivingEntity) threat;
        BodyData d = Body.data(player);
        long now = Body.realNow(player);
        ThreatSet.Fight f = ThreatSet.fight(player, d.combatUntil > now);
        ThreatSet.track(f, living, now);
        Body.markFight(player);
        if (kind == Kind.DEALT) {
            return 0.0;
        }
        return trySurge(player, f, weight(player, living), kind == Kind.BOSS ? RESPIKE_BOSS_CAP : RESPIKE_ROLLING_CAP);
    }

    /**
     * A boss changed phase (rule 1; no host hook, other mods call this): a threat event and a surge try with the rolling
     * cap lifted to 0.9. Returns whether adrenaline rose.
     */
    public static boolean bossPhase(ServerPlayer player, LivingEntity boss) {
        return engage(player, boss, Kind.BOSS) > 0;
    }

    /** Rules 3-5: the size, the rate, the onset ceiling and the rolling cap; the rise through {@link Body#surge}. */
    static double trySurge(ServerPlayer player, ThreatSet.Fight f, double t, double rollingCap) {
        BodyData d = Body.data(player);
        long now = Body.realNow(player);
        long from = now - RESPIKE_WINDOW_TICKS;
        d.surges.removeIf(s -> s < from);
        while (d.surges.size() > RESPIKE_RING) {
            d.surges.remove(0);
        }
        for (int i = d.gainTicks.size() - 1; i >= 0; i--) {
            if (d.gainTicks.get(i) < from) {
                d.gainTicks.remove(i);
                d.gains.remove(i);
            }
        }
        long last = Long.MIN_VALUE;
        for (long s : d.surges) {
            last = Math.max(last, s);
        }
        if (last != Long.MIN_VALUE && now - last < RESPIKE_RATE_TICKS) {
            return 0.0;
        }
        int n = d.surges.size();
        double gain = RESPIKE_SIZE * t * Math.pow(RESPIKE_SHRINK, n);
        double a = Body.read(player).adrenaline();
        boolean respike = !Double.isNaN(f.onset);
        if (respike) {
            gain = Math.min(gain, Math.max(0.0, f.onset - a));
            double gained = 0.0;
            for (double g : d.gains) {
                gained += g;
            }
            gain = Math.min(gain, Math.max(0.0, rollingCap - gained));
        }
        gain = Math.min(gain, 1.0 - a);
        if (gain <= EPS) {
            return 0.0;
        }
        d.surges.add(now);
        while (d.surges.size() > RESPIKE_RING) {
            d.surges.remove(0);
        }
        if (respike) {
            d.gainTicks.add(now);
            d.gains.add(gain);
        } else {
            f.onset = Math.min(1.0, a + gain);
        }
        Body.surge(player, gain, SURGE_STRAIN);
        return gain;
    }

    // ---- events ----

    /** A hit taken. LOWEST, not cancelled: a dodged or cancelled hit never landed. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && Physiology.applies(player)) {
            hitTaken(player, event.getSource());
        }
    }

    /** A shield block (the hit was aimed and stopped). */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        if (event.getBlocked() && event.getEntity() instanceof ServerPlayer player && Physiology.applies(player)) {
            Entity attacker = event.getDamageSource().getEntity();
            if (attacker != null && attacker != player) {
                engage(player, attacker, Kind.BLOCK);
            }
        }
    }

    /** A parry (perfect block). */
    @SubscribeEvent
    public static void onPerfectBlock(PerfectBlockEvent event) {
        if (event.defender() instanceof ServerPlayer player && event.attacker() != null && Physiology.applies(player)) {
            engage(player, event.attacker(), Kind.BLOCK);
        }
    }

    /**
     * A new target: on the player within 24 blocks, a trigger; away from a player, the threat leaves that player's set.
     * LOWEST, not cancelled: the target other mods let stand. The event fires before the target is set, so the mob's
     * current target is the old one.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        LivingEntity mob = event.getEntity();
        if (mob.level().isClientSide()) {
            return;
        }
        LivingEntity next = event.getNewAboutToBeSetTarget();
        LivingEntity old = mob instanceof Mob m ? m.getTarget() : null;
        if (old instanceof ServerPlayer was && was != next) {
            ThreatSet.drop(was.getUUID(), mob);
        }
        if (next instanceof ServerPlayer player && next != old && Physiology.applies(player)
                && mob.distanceToSqr(player) <= THREAT_RANGE * THREAT_RANGE) {
            engage(player, mob, Kind.TARGET);
        }
    }

    @SubscribeEvent
    public static void onTagsUpdated(TagsUpdatedEvent event) {
        POWER.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ThreatSet.clear();
        POWER.clear();
    }
}
