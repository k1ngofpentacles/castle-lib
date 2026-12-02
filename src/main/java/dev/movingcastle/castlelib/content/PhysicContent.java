package dev.movingcastle.castlelib.content;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.consume.PurgeDraughtItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Physiology items (part 2c2): the Purge Draught (§9.4.1a). Inited from {@link ElectrumContent#init}, so
 * {@code CastleLib.java} stays untouched. Data (model, lang, recipe, consumable and magic-cost rows) by
 * {@code tools/gen_consumables.py}; the tint by {@code client/PhysicColors}.
 */
public final class PhysicContent {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CastleLib.MODID);

    public static final DeferredItem<PurgeDraughtItem> PURGE_DRAUGHT = ITEMS.registerItem("purge_draught",
            PurgeDraughtItem::new, new Item.Properties().stacksTo(16));

    private PhysicContent() {
    }

    public static void init(IEventBus modBus) {
        ITEMS.register(modBus);
        modBus.addListener(PhysicContent::onTabs);
    }

    private static void onTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) {
            event.accept(PURGE_DRAUGHT);
        }
    }
}
