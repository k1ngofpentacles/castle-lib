package dev.movingcastle.castlelib.combat.use;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * lq-344 S3r (PROVISIONAL(release-signal), lane call): the argument of {@code castlelib:release}, what an item use that ended by
 * release did. Pure (no client classes). Arg table: {@link #NOTHING} 0 (released early, or a riptide trident out of water and
 * rain), {@link #FIRED} 1 (the item fired: a thrown trident, a loosed arrow, a loaded crossbow, or any other use animation),
 * {@link #RIPTIDE} 2 (a riptide trident in water or rain: the player launches).
 *
 * <p>Vanilla lines (NeoForm 1.21.1, javap): {@code TridentItem.releaseUsing}: ticks used = {@code getUseDuration - timeLeft},
 * below {@link TridentItem#THROW_THRESHOLD_TIME} nothing; {@code EnchantmentHelper.getTridentSpinAttackStrength} above 0 and not
 * {@code isInWaterOrRain} nothing; spin 0 throws, spin above 0 in water or rain launches. {@code BowItem.releaseUsing}:
 * {@code getPowerForTime(ticksUsed)} below 0.1 (a literal in vanilla, no constant) nothing. {@code CrossbowItem.releaseUsing}: the
 * private {@code getPowerForTime} is ticks used over {@code getChargeDuration}, clamped to 1; the load happens at power 1.
 */
public final class UseRelease {
    public static final int NOTHING = 0;
    public static final int FIRED = 1;
    public static final int RIPTIDE = 2;
    /**
     * lq-344 S3t (PROVISIONAL(release-signal)): bit added to {@link #FIRED} when the item left the hand for good: a trident thrown by a
     * player without infinite materials ({@code TridentItem.releaseUsing} removes it only when {@code !player.hasInfiniteMaterials()},
     * javap offsets 188-200). A survival throw is 5, a creative throw 1.
     */
    public static final int GONE = 4;
    /** BowItem.releaseUsing's own cut (a literal there): below this power the arrow is not loosed. */
    private static final float BOW_MIN_POWER = 0.1F;

    private UseRelease() {
    }

    /**
     * @param ticksUsed         the item's use duration minus the ticks left, as {@code releaseUsing} reads it
     * @param spin              {@code EnchantmentHelper.getTridentSpinAttackStrength} (trident only)
     * @param crossbowChargeTicks {@code CrossbowItem.getChargeDuration} (crossbow only)
     */
    public static int arg(UseAnim anim, int ticksUsed, float spin, boolean inWaterOrRain, int crossbowChargeTicks) {
        return arg(anim, ticksUsed, spin, inWaterOrRain, crossbowChargeTicks, true);
    }

    /** As above; {@code infiniteMaterials} = {@code Player.hasInfiniteMaterials()}: false adds {@link #GONE} to a thrown trident. */
    public static int arg(UseAnim anim, int ticksUsed, float spin, boolean inWaterOrRain, int crossbowChargeTicks, boolean infiniteMaterials) {
        if (anim == UseAnim.SPEAR) {
            if (ticksUsed < TridentItem.THROW_THRESHOLD_TIME) return NOTHING;
            if (spin > 0.0F) return inWaterOrRain ? RIPTIDE : NOTHING;
            return infiniteMaterials ? FIRED : FIRED | GONE;
        }
        if (anim == UseAnim.BOW) return BowItem.getPowerForTime(ticksUsed) >= BOW_MIN_POWER ? FIRED : NOTHING;
        if (anim == UseAnim.CROSSBOW) return ticksUsed >= crossbowChargeTicks ? FIRED : NOTHING;
        return FIRED;
    }

    /** From the entity and the stack of a {@code LivingEntityUseItemEvent.Stop} ({@code timeLeft} = its {@code getDuration()}). */
    public static int of(LivingEntity entity, ItemStack stack, int timeLeft) {
        UseAnim anim = stack.getUseAnimation();
        int used = stack.getUseDuration(entity) - timeLeft;
        if (anim == UseAnim.SPEAR) {
            float spin = EnchantmentHelper.getTridentSpinAttackStrength(stack, entity);
            boolean wet = entity instanceof Player p && p.isInWaterOrRain();
            boolean infinite = !(entity instanceof Player pl) || pl.hasInfiniteMaterials();
            return arg(anim, used, spin, wet, 0, infinite);
        }
        if (anim == UseAnim.CROSSBOW) return arg(anim, used, 0.0F, false, CrossbowItem.getChargeDuration(stack, entity));
        return arg(anim, used, 0.0F, false, 0);
    }
}
