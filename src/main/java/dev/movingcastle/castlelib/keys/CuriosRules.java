package dev.movingcastle.castlelib.keys;

import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

/** Curios-backed rules. Only {@link KeyRule#curio} touches this class, and only when {@code curios} is loaded. */
final class CuriosRules {
    private CuriosRules() {
    }

    static KeyRule slot(String slotId, Predicate<ItemStack> test) {
        return player -> CuriosApi.getCuriosInventory(player)
                .flatMap(inv -> inv.getStacksHandler(slotId))
                .map(handler -> {
                    IDynamicStackHandler stacks = handler.getStacks();
                    for (int i = 0; i < stacks.getSlots(); i++) {
                        ItemStack stack = stacks.getStackInSlot(i);
                        if (!stack.isEmpty() && test.test(stack)) {
                            return true;
                        }
                    }
                    return false;
                }).orElse(false);
    }
}
