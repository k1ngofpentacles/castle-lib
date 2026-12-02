package dev.movingcastle.castlelib.combat.window;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.combat.CombatHooks;
import java.util.Objects;
import java.util.function.ToIntFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

/**
 * The perfect block (user decision C-2, 2026-12-01: "no riposte window, only perfect block style mechanic; riposte type
 * functionality is in the spell"), players and mobs alike, melee and projectiles alike.
 * <p>
 * Raising an item that can {@link ItemAbilities#SHIELD_BLOCK} opens {@link #KIND} for {@link #BLOCK_DELAY_TICKS} plus
 * {@link #perfectBlockTicks} (the latter scaled by {@link CombatHooks#windowScale} in {@link CombatWindows#open}). A
 * shield block while it is open is a perfect block, once per raise: the shield takes no durability and
 * {@link PerfectBlockEvent} is posted. Nothing else changes: the block is vanilla's, the attacker is not touched, and the
 * defender's poise is untouched because part 2 ({@code Poise.onDamagePost}) already skips a fully blocked hit.
 */
@EventBusSubscriber(modid = CastleLib.MODID)
public final class PerfectBlock {
    public static final ResourceLocation KIND = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "perfect_block");
    /** Perfect-block window before scaling, counted from the first tick the shield can block (GUESS, design section 2; Epic Fight uses 8). */
    public static final int PERFECT_BLOCK_TICKS = 6;
    /**
     * Vanilla's block delay: {@code LivingEntity.isBlocking()} (1.21.1) is true only once
     * {@code getUseDuration(useItem, this) - useItemRemaining >= 5}. The window opens at the raise and its
     * {@link #PERFECT_BLOCK_TICKS} count from here (lane answer, 2026-12-01).
     */
    public static final int BLOCK_DELAY_TICKS = 5;

    private static volatile ToIntFunction<LivingEntity> perfectBlockTicks = e -> PERFECT_BLOCK_TICKS;

    private PerfectBlock() {
    }

    /** The base perfect-block window of {@code entity} (the moveset's value once part 3 sets the hook). */
    public static int perfectBlockTicks(LivingEntity entity) {
        return perfectBlockTicks.applyAsInt(entity);
    }

    /** Part 3 sets this from the moveset; the default is {@link #PERFECT_BLOCK_TICKS}. */
    public static void setPerfectBlockTicks(ToIntFunction<LivingEntity> f) {
        perfectBlockTicks = Objects.requireNonNull(f);
    }

    /** The current hook (for wrapping). */
    public static ToIntFunction<LivingEntity> perfectBlockTicksHook() {
        return perfectBlockTicks;
    }

    @SubscribeEvent
    public static void useStart(LivingEntityUseItemEvent.Start event) {
        LivingEntity entity = event.getEntity();
        if (!entity.level().isClientSide && event.getItem().canPerformAction(ItemAbilities.SHIELD_BLOCK)
                && !(dev.movingcastle.castlelib.combat.poise.PoiseData.staggerRules().closePerfectBlock()
                        && dev.movingcastle.castlelib.combat.poise.Poise.isStaggered(entity))) {
            // stagger rule close_perfect_block (council C-4): a raise while staggered is a plain block only
            CombatWindows.open(entity, KIND, BLOCK_DELAY_TICKS, perfectBlockTicks(entity));
        }
    }

    /** Lowest priority, so the no-durability reward is the final word on the shield damage of a perfect block. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void blocked(LivingShieldBlockEvent event) {
        LivingEntity defender = event.getEntity();
        if (!event.getBlocked() || defender.level().isClientSide || !CombatWindows.consume(defender, KIND)) {
            return;
        }
        event.setShieldDamage(0.0F);
        LivingEntity attacker = event.getDamageSource().getEntity() instanceof LivingEntity living && living != defender
                ? living : null;
        NeoForge.EVENT_BUS.post(new PerfectBlockEvent(defender, attacker, event.getDamageSource()));
    }
}
