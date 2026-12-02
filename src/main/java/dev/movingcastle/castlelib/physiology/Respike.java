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
import net.minecraft.world.phys.Vec3;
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
 * threat weight T at least 0.25. A surge is {@code 0.35 x I x 0.6^n}, at most 0.9 (rule 3 as changed by §5.2a, USER R-2;
 * n = surges in the last 10 min from the ring of 4; I the fight intensity, {@link #intensity}), at most one per 20 s, at
 * most 0.6 gained by re-spikes in a rolling 10 min (0.9 for a boss phase), and adds 0.10 strain (rules 4-5). The first-onset
 * ceiling is dropped (USER R-2). Intensity is read once at the trigger (numbers, health, surprise: one dot product, no
 * raycast, no scan) and never triggers a surge itself. Event-fed: no tick work outside {@link ThreatSet}'s 2 Hz read.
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
     * the attributes read now), at most 1; the elite and boss tags give 1. USER(R-1, option 2): T is against the player's
     * own stats at the trigger: ATTACK_DAMAGE (the held weapon's modifiers apply to it) and MAX_HEALTH, read when called.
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
        boolean fresh = !ThreatSet.contains(f, living);
        ThreatSet.track(f, living, now);
        Body.markFight(player);
        if (kind == Kind.DEALT) {
            return 0.0;
        }
        boolean surprise = surprised(player, living, kind, fresh);
        double i = intensity(weight(player, living), f.threats.size(), healthFraction(player), surprise);
        return trySurge(player, f, i, kind == Kind.BOSS ? RESPIKE_BOSS_CAP : RESPIKE_ROLLING_CAP);
    }

    // ---- fight intensity (§5.2a, USER R-2 design 1) ----

    private static final double VIEW_COS = Math.cos(Math.toRadians(VIEW_CONE_HALF_ANGLE));

    /**
     * Fight intensity {@code I = min(T, 1) x fN x fH x fS} (§5.2a): {@code fN = 1 + 0.25 x (min(N, 5) - 1)} (N the qualified
     * threats in the set at the trigger, the engaging one counted, at least 1), {@code fH = 1 + 0.8 x (1 - health)} (health
     * the fraction of max health, clamped 0..1), {@code fS = 1 + 0.6 x S}. Pure.
     */
    public static double intensity(double t, int n, double health, boolean surprise) {
        int count = Math.max(1, Math.min(n, INTENSITY_NUMBERS_CAP));
        double fN = 1.0 + INTENSITY_NUMBERS_STEP * (count - 1);
        double fH = 1.0 + INTENSITY_HEALTH * (1.0 - Math.max(0.0, Math.min(1.0, health)));
        double fS = 1.0 + INTENSITY_SURPRISE * (surprise ? 1.0 : 0.0);
        return Math.min(Math.max(0.0, t), 1.0) * fN * fH * fS;
    }

    /** A surge's size before the rate and rolling caps: {@code 0.35 x I x 0.6^n}, at most 0.9 (§5.2a). Pure. */
    public static double size(double intensity, int recent) {
        return Math.min(INTENSITY_SIZE_MAX, RESPIKE_SIZE * intensity * Math.pow(RESPIKE_SHRINK, recent));
    }

    /** The player's health fraction at the trigger (§5.2a H). */
    static double healthFraction(ServerPlayer player) {
        float max = player.getMaxHealth();
        return max <= 0.0F ? 1.0 : Math.max(0.0, Math.min(1.0, player.getHealth() / max));
    }

    /**
     * Whether {@code threat} is outside the player's view cone: the look vector ({@code getViewVector(1)}) against the
     * direction from the player's eye to the threat's eye, half-angle 55 degrees; one dot product, no raycast (a mob behind
     * a wall inside the cone counts as seen). A threat at the player's eye counts as seen.
     */
    public static boolean outsideView(ServerPlayer player, Entity threat) {
        Vec3 to = threat.getEyePosition().subtract(player.getEyePosition());
        double len = to.length();
        if (len < 1e-6) {
            return false;
        }
        return player.getViewVector(1.0F).dot(to) < VIEW_COS * len;
    }

    /**
     * Surprise S, design 1 (§5.2a, USER R-2), a snapshot at the trigger: (a) a hit or blocked hit from outside the view
     * cone, or (b) a threat that engages (hits, aimed hit, target) within 6 blocks and was not in the threat set before
     * this event. A boss phase is neither. Never a trigger by itself (rule 1).
     */
    static boolean surprised(ServerPlayer player, LivingEntity threat, Kind kind, boolean fresh) {
        if (kind == Kind.BOSS || kind == Kind.DEALT) {
            return false;
        }
        if ((kind == Kind.HIT || kind == Kind.BLOCK) && outsideView(player, threat)) {
            return true;
        }
        return fresh && threat.distanceToSqr(player) <= INTENSITY_AMBUSH_RANGE * INTENSITY_AMBUSH_RANGE;
    }

    /**
     * A boss changed phase (rule 1; no host hook, other mods call this): a threat event and a surge try with the rolling
     * cap lifted to 0.9. Returns whether adrenaline rose.
     */
    public static boolean bossPhase(ServerPlayer player, LivingEntity boss) {
        return engage(player, boss, Kind.BOSS) > 0;
    }

    /**
     * Rules 3-5 with §5.2a: the size from {@code intensity}, the rate and the rolling cap (no onset ceiling, USER
     * R-2); the rise through {@link Body#surge}.
     */
    static double trySurge(ServerPlayer player, ThreatSet.Fight f, double intensity, double rollingCap) {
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
        // step 3: the adrenaline_peak stat (a cost makes the peak smaller) scales the size before the caps, so the rolling
        // cap counts what was actually gained
        double gain = size(intensity, n) * Body.peakScale(player);
        double a = Body.read(player).adrenaline();
        boolean respike = !Double.isNaN(f.onset);
        if (respike) {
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
