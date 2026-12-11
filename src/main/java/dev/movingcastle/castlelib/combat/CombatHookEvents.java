package dev.movingcastle.castlelib.combat;

import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Applies the three hook points that need an event (physiology §6.3): melee damage dealt, bow and crossbow draw time, and
 * attack recharge. Neutral hooks change nothing (no modifier, no amount change). Server side only, players only.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class CombatHookEvents {
    /** The transient attack-speed modifier carrying {@link CombatHooks#attackRechargeScale}. */
    public static final ResourceLocation ATTACK_SPEED_ID =
            ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "physiology_attack_speed");
    /** Changes smaller than this do not touch the modifier (no attribute sync churn). */
    private static final double MODIFIER_STEP = 0.005;

    private CombatHookEvents() {
    }

    /**
     * Sets the attack-speed modifier to {@code attackRechargeScale - 1} (multiplied total), or removes it at 1. Called at
     * action time: after a swing, and by physiology after each body write.
     */
    public static void refreshAttackSpeed(Player player) {
        if (player.level().isClientSide()) {
            return;
        }
        AttributeInstance inst = player.getAttribute(Attributes.ATTACK_SPEED);
        if (inst == null) {
            return;
        }
        double amount = CombatHooks.attackRechargeScale(player) - 1.0;
        AttributeModifier current = inst.getModifier(ATTACK_SPEED_ID);
        if (amount > -MODIFIER_STEP / 2) {
            if (current != null) {
                inst.removeModifier(ATTACK_SPEED_ID);
            }
            return;
        }
        if (current == null || Math.abs(current.amount() - amount) >= MODIFIER_STEP) {
            inst.addOrUpdateTransientModifier(new AttributeModifier(ATTACK_SPEED_ID, amount,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    /** After the swing's own listeners (physiology spends at LOW): the next recharge uses the new scale. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttack(AttackEntityEvent event) {
        refreshAttackSpeed(event.getEntity());
    }

    /** Melee damage dealt x {@link CombatHooks#meleeDamageScale} (a player's own swing, sweep hits included). */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        DamageSource source = event.getSource();
        if (!source.is(DamageTypes.PLAYER_ATTACK) || !(source.getDirectEntity() instanceof Player player)
                || source.getEntity() != player || player.level().isClientSide()) {
            return;
        }
        double scale = CombatHooks.meleeDamageScaleForHit(player);
        if (scale < 1.0) {
            event.setAmount((float) (event.getAmount() * scale));
        }
    }

    /**
     * Draw time x {@link CombatHooks#drawTimeScale}. Bows and crossbows read the charge as {@code useDuration - remaining},
     * so adding {@code base x (scale - 1)} ticks to the start duration delays full draw to {@code base x scale}: base is
     * the bow's {@link BowItem#MAX_DRAW_DURATION} and the crossbow's charge duration. Server only: the client's pull
     * animation stays vanilla.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide() || !(entity instanceof Player)) {
            return;
        }
        ItemStack stack = event.getItem();
        int base;
        if (stack.getItem() instanceof BowItem) {
            base = BowItem.MAX_DRAW_DURATION;
        } else if (stack.getItem() instanceof CrossbowItem) {
            base = CrossbowItem.getChargeDuration(stack, entity);
        } else {
            return;
        }
        double scale = CombatHooks.drawTimeScale(entity);
        if (scale > 1.0) {
            event.setDuration(event.getDuration() + extraDrawTicks(base, scale));
        }
    }

    /** The ticks added to a draw of {@code base} ticks at {@code scale} (rounded). */
    public static int extraDrawTicks(int base, double scale) {
        return (int) Math.round(base * (scale - 1.0));
    }

    /** PROVISIONAL(physiology-cost-after-hit): the noted pre-swing scale is per player; drop it at logout. */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        CombatHooks.forgetPreSwing(event.getEntity());
    }
}
