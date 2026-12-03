package dev.movingcastle.castlelib.keys;

import com.leclowndu93150.thaumaturge.api.capability.PlayerResearchAccess;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * Whether a key would do something for this player right now (docs/design/castle-lib-dynamic-keybinds.md, K1: evaluated
 * lazily, at a press, when Controls opens, when a radial or inventory opens; never per tick). Common code: a rule only
 * reads the player, so it also runs on a server player. Keep predicates cheap.
 */
@FunctionalInterface
public interface KeyRule {
    KeyRule ALWAYS = player -> true;

    boolean test(Player player);

    static KeyRule always() {
        return ALWAYS;
    }

    default KeyRule and(KeyRule other) {
        return player -> test(player) && other.test(player);
    }

    default KeyRule or(KeyRule other) {
        return player -> test(player) || other.test(player);
    }

    static KeyRule not(KeyRule rule) {
        return player -> !rule.test(player);
    }

    /** A server-set flag ({@link KeyFlags#setFlag}); on the client it reads the owner-synced copy. */
    static KeyRule flag(ResourceLocation id) {
        return player -> KeyFlags.has(player, id);
    }

    /** The stack in an equipment slot matches. */
    static KeyRule equipped(EquipmentSlot slot, Predicate<ItemStack> test) {
        return player -> test.test(player.getItemBySlot(slot));
    }

    /** A stack in the Curios slot type {@code slotId} matches. Never true when Curios is not loaded. */
    static KeyRule curio(String slotId, Predicate<ItemStack> test) {
        if (!ModList.get().isLoaded("curios")) {
            return player -> false;
        }
        return CuriosRules.slot(slotId, test);
    }

    /** Thaumaturge research entry {@code id} is complete (its knowledge attachment, which is synced to the owner). */
    static KeyRule research(ResourceLocation id) {
        return player -> PlayerResearchAccess.of(player).hasCompleted(id);
    }
}
