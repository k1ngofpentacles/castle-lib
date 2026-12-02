// Two classes named BotaniaMana merged, method bodies unchanged:
//  - refillOnHotbar, refill, costFor, MANA_PER_CENTIVIS: Forbidden Magic: Reforged port (MIT port code; original Forbidden Magic content WTFPL).
//  - take, give, tenths: Thaumic Concilium port (MIT port code; original Thaumic Concilium by ilya3point999k, WTFPL/CC0).
package dev.movingcastle.castlelib.shared.botania;

import com.leclowndu93150.thaumaturge.api.aspect.IAspect;
import com.leclowndu93150.thaumaturge.api.aspect.TTAspects;
import com.leclowndu93150.thaumaturge.content.wands.WandVisHelper;
import com.leclowndu93150.thaumaturge.registry.TTWandParts;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import velrondevs.botania.api.mana.ManaItem;
import velrondevs.botania.api.mana.ManaItemHandler;
import velrondevs.botania.xplat.XplatAbstractions;

/**
 * Botania mana helpers shared by Forbidden Magic and Thaumic Concilium. Only loaded when Botania (Botania Revived) is installed; callers
 * guard with {@code ModList.isLoaded("botania")}.
 *
 * <p>Forbidden Magic's half: the livingwood and dreamwood rods' mana-to-vis conversion (Forbidden Magic's {@code YandereWandUpdate}): every two
 * seconds, while the wand is on the hotbar, each primal that isn't full takes up to one vis, paid from the mana
 * tablets, rings and other mana items the player carries, at {@link #MANA_PER_CENTIVIS} mana per centivis (one less
 * point with a manasteel or elementium cap).
 *
 * <p>Concilium's half: the mana a player carries, for the Astral Monitor and the lithograph HUD (original: the sum of {@code IManaItem}
 * mana over the inventory and baubles, skipping items that don't export). Botania's own handler lists the mana items
 * in the inventory and in its accessories (Curios) slots.
 */
public final class BotaniaMana {
    /** Forbidden Magic's {@code Config.manavis} default: mana per 0.01 vis. */
    public static final int MANA_PER_CENTIVIS = 8;
    private static final int PERIOD = 40;
    private static final int PER_TICK = 100;

    private BotaniaMana() {
    }

    // ---- Forbidden Magic ----

    public static void refillOnHotbar(ItemStack wand, Player player) {
        if (player.tickCount % PERIOD == 0 && onHotbar(wand, player)) {
            refill(wand, player, costFor(wand));
        }
    }

    /** One refill pass at {@code manaPerCentivis}; callers handle the period. Also used by Thaumic Concilium's bracelets. */
    public static void refill(ItemStack wand, Player player, int manaPerCentivis) {
        int max = WandVisHelper.getMaxVis(wand);
        for (ResourceKey<IAspect> primal : TTAspects.PRIMALS) {
            int deficit = Math.min(PER_TICK, max - WandVisHelper.getVis(wand, primal));
            if (deficit > 0 && ManaItemHandler.instance().requestManaExact(wand, player, manaPerCentivis * deficit, true)) {
                WandVisHelper.addRealVis(wand, primal, deficit, true);
            }
        }
    }

    /** Manasteel and elementium caps make the conversion cheaper. */
    public static int costFor(ItemStack wand) {
        ResourceLocation cap = TTWandParts.caps().getKey(WandVisHelper.getParts(wand).cap());
        boolean botanical = cap != null && "forbiddenmagic".equals(cap.getNamespace())
                && ("manasteel".equals(cap.getPath()) || "elementium".equals(cap.getPath()));
        return Math.max(0, botanical ? MANA_PER_CENTIVIS - 2 : MANA_PER_CENTIVIS);
    }

    private static boolean onHotbar(ItemStack wand, Player player) {
        for (int slot = 0; slot < 9; slot++) {
            if (player.getInventory().getItem(slot) == wand) {
                return true;
            }
        }
        return false;
    }

    // ---- Thaumic Concilium ----

    /** The Drainage Syringe's draw from a player (original {@code suckMana}): up to {@code amount} mana out of their mana items. */
    public static int take(Player victim, ItemStack syringe, int amount) {
        return ManaItemHandler.instance().requestMana(syringe, victim, amount, true);
    }

    /** The Drainage Syringe's return (original {@code dispatchManaExact}): {@code amount} mana into the user's mana items. */
    public static boolean give(Player user, ItemStack syringe, int amount) {
        return ManaItemHandler.instance().dispatchManaExact(syringe, user, amount, true);
    }

    /** Tenths of the player's mana capacity held, minus one as the original did, or -1 (nothing to show). */
    public static int tenths(Player player) {
        long total = 0;
        long max = 0;
        ManaItemHandler handler = ManaItemHandler.instance();
        for (ItemStack stack : handler.getManaItems(player)) {
            ManaItem item = XplatAbstractions.INSTANCE.findManaItem(stack);
            if (item != null && !item.isNoExport()) {
                total += item.getMana();
                max += item.getMaxMana();
            }
        }
        for (ItemStack stack : handler.getManaAccesories(player)) {
            ManaItem item = XplatAbstractions.INSTANCE.findManaItem(stack);
            if (item != null && !item.isNoExport()) {
                total += item.getMana();
                max += item.getMaxMana();
            }
        }
        if (max <= 0) {
            return -1;
        }
        return Mth.clamp(Math.round((float) total / (float) max * 10.0F) - 1, -1, 9);
    }
}
