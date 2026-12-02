package dev.movingcastle.castlelib.combat.moveset;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;

/**
 * Server effects of the movesets (design section 4): damage multiplier, poise damage (through {@link CombatHooks}), and
 * the sweep arc that replaces vanilla's sweep. Players only this step. No tick handler: everything runs inside the
 * attack's own events.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class MovesetEvents {
    /** Half-height of the sweep search box above and below the attacker's box (GUESS, card C-3). */
    public static final double SWEEP_VERTICAL = 1.0;
    /** Knockback of a sweep hit (vanilla's value). */
    public static final float SWEEP_KNOCKBACK = 0.4F;

    private MovesetEvents() {
    }

    @SubscribeEvent
    public static void onAddListeners(AddReloadListenerEvent event) {
        event.addListener(new Movesets.Listener());
    }

    @SubscribeEvent
    public static void onTags(TagsUpdatedEvent event) {
        Movesets.clearCache();
    }

    /** Melee damage x the main hand moveset's {@code damage} (direct player attacks, sweep hits included). */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        DamageSource source = event.getSource();
        if (!source.is(DamageTypes.PLAYER_ATTACK) || !(source.getDirectEntity() instanceof Player player)
                || source.getEntity() != player || player.level().isClientSide()) {
            return;
        }
        Optional<Moveset> moveset = Movesets.forItem(player.getMainHandItem());
        if (moveset.isEmpty() || moveset.get().damage() == 1.0) {
            return;
        }
        event.setAmount((float) (event.getAmount() * moveset.get().damage()));
    }

    /**
     * Switch for the sweep replacement (on by default; tests turn it off to show vanilla's sweep would exceed the cap).
     * Off: movesets leave {@link SweepAttackEvent} untouched.
     */
    public static void setSweepReplacement(boolean on) {
        replaceSweep = on;
    }

    public static boolean sweepReplacement() {
        return replaceSweep;
    }

    private static volatile boolean replaceSweep = true;

    /** A sweep owed by the swing in progress: run when its main target takes the damage (same attacker, same tick). */
    private record Pending(int targetId, long gameTime, Moveset.Sweep sweep, float charge, float baseDamage) {
    }

    /** Attacker UUID -> the sweep its current swing owes. At most one per player; overwritten by the next swing. */
    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    /**
     * NeoForge 21.1 fires {@link SweepAttackEvent} inside {@code Player.attack} after the sweep decision and before the
     * main target is hurt (and before the attack strength is reset). Our sweep replaces vanilla's and nothing more: it is
     * owed only when the event says the swing sweeps (vanilla's rule: full charge, no crit, no sprint hit, on the ground,
     * not moving fast, a {@code SWORD_SWEEP} weapon; read at LOW priority so other mods' changes count). Vanilla's sweep
     * is switched off (cancel with sweeping false, as the event's javadoc asks) and the arc runs from
     * {@link #onDamagePost} when the main target takes the damage, the place vanilla sweeps (after a landed hit).
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onSweep(SweepAttackEvent event) {
        Player player = event.getEntity();
        if (!replaceSweep || !(player.level() instanceof ServerLevel)) {
            return;
        }
        Optional<Moveset> moveset = Movesets.forItem(player.getMainHandItem());
        if (moveset.isEmpty() || moveset.get().sweep().isEmpty()) {
            return;
        }
        boolean vanillaWould = event.isSweeping();
        event.setSweeping(false);
        event.setCanceled(true);
        if (!vanillaWould) {
            PENDING.remove(player.getUUID());
            return;
        }
        Entity target = event.getTarget();
        float charge = player.getAttackStrengthScale(0.5F);
        DamageSource source = player.damageSources().playerAttack(player);
        // vanilla's f at the sweep: attack x (0.2 + 0.8 charge^2) + the item's bonus (no crit: a crit swing never sweeps)
        float f = (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE) * (0.2F + charge * charge * 0.8F);
        f += player.getWeaponItem().getItem().getAttackDamageBonus(target, f, source);
        PENDING.put(player.getUUID(), new Pending(target.getId(), player.level().getGameTime(), moveset.get().sweep().get(),
                charge, f));
    }

    /** Runs the owed sweep once the main target of that swing has taken its damage. */
    @SubscribeEvent
    public static void onDamagePost(LivingDamageEvent.Post event) {
        if (PENDING.isEmpty()) {
            return;
        }
        DamageSource source = event.getSource();
        if (!source.is(DamageTypes.PLAYER_ATTACK) || !(source.getEntity() instanceof Player player)
                || source.getDirectEntity() != player || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        Pending pending = PENDING.get(player.getUUID());
        if (pending == null || pending.targetId() != event.getEntity().getId()) {
            return;
        }
        PENDING.remove(player.getUUID());
        if (pending.gameTime() != level.getGameTime()) {
            return;
        }
        sweep(level, player, event.getEntity(), pending);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
    }

    /** The entities the arc would hit, nearest first, at most {@code targets}. */
    public static List<LivingEntity> sweepTargets(Player player, Entity mainTarget, Moveset.Sweep sweep) {
        double reach = sweep.reach();
        double reachSq = reach * reach;
        double halfArc = sweep.arcDeg() / 2.0;
        float yaw = player.getYRot();
        double lookX = -Mth.sin(yaw * Mth.DEG_TO_RAD);
        double lookZ = Mth.cos(yaw * Mth.DEG_TO_RAD);
        double cosHalf = Math.cos(Math.toRadians(halfArc));
        AABB box = player.getBoundingBox().inflate(reach, SWEEP_VERTICAL, reach);
        List<LivingEntity> hits = new ArrayList<>();
        for (LivingEntity e : player.level().getEntitiesOfClass(LivingEntity.class, box)) {
            if (e == player || e == mainTarget || !e.isAlive() || e.isSpectator() || player.isAlliedTo(e)
                    || (e instanceof ArmorStand stand && stand.isMarker())
                    || player.distanceToSqr(e) >= reachSq) {
                continue;
            }
            double dx = e.getX() - player.getX();
            double dz = e.getZ() - player.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (halfArc < 180.0 && len > 1.0E-4 && (dx * lookX + dz * lookZ) / len < cosHalf) {
                continue;
            }
            hits.add(e);
        }
        hits.sort(Comparator.comparingDouble(player::distanceToSqr));
        return hits.size() > sweep.targets() ? new ArrayList<>(hits.subList(0, sweep.targets())) : hits;
    }

    /**
     * Vanilla's sweep share ({@code Player.attack}): {@code 1 + SWEEPING_DAMAGE_RATIO x f}, where {@code f} is the attack
     * damage scaled by the charge plus the item's bonus (taken when the swing was decided), then the weapon's
     * enchantments, times the charge. The moveset's damage multiplier is applied by {@link #onIncomingDamage} like on
     * any other hit.
     */
    private static void sweep(ServerLevel level, Player player, Entity mainTarget, Pending pending) {
        List<LivingEntity> hits = sweepTargets(player, mainTarget, pending.sweep());
        if (hits.isEmpty()) {
            return;
        }
        float charge = pending.charge();
        float share = 1.0F + (float) player.getAttributeValue(Attributes.SWEEPING_DAMAGE_RATIO) * pending.baseDamage();
        DamageSource source = player.damageSources().playerAttack(player);
        float sin = Mth.sin(player.getYRot() * Mth.DEG_TO_RAD);
        float cos = -Mth.cos(player.getYRot() * Mth.DEG_TO_RAD);
        for (LivingEntity e : hits) {
            float amount = EnchantmentHelper.modifyDamage(level, player.getWeaponItem(), e, source, share) * charge;
            e.knockback(SWEEP_KNOCKBACK, sin, cos);
            e.hurt(source, amount);
            EnchantmentHelper.doPostAttackEffects(level, e, source);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP,
                player.getSoundSource(), 1.0F, 1.0F);
        player.sweepAttack();
    }

    /** Mod bus: sets the poise damage hook (the moveset's {@code poise_damage}, else the default). */
    @EventBusSubscriber(modid = CastleLib.MODID, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {
        }

        @SubscribeEvent
        public static void onCommonSetup(FMLCommonSetupEvent event) {
            CombatHooks.setPoiseDamage((attacker, stack) -> Movesets.forItem(stack)
                    .flatMap(Moveset::poiseDamage)
                    .map(Double::doubleValue)
                    .orElseGet(() -> CombatHooks.defaultPoiseDamage(attacker, stack)));
            // Part 1's perfect block reads the main-hand moveset's window, else its own default.
            java.util.function.ToIntFunction<net.minecraft.world.entity.LivingEntity> fallback =
                    dev.movingcastle.castlelib.combat.window.PerfectBlock.perfectBlockTicksHook();
            dev.movingcastle.castlelib.combat.window.PerfectBlock.setPerfectBlockTicks(e -> {
                int t = Movesets.perfectBlockTicks(e);
                return t >= 0 ? t : fallback.applyAsInt(e);
            });
        }
    }
}
