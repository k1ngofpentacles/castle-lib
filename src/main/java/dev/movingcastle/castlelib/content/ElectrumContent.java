package dev.movingcastle.castlelib.content;

import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Electrum (0.5.0): an ingot, a nugget and a block, so the pack's electrum recipes (Forestry smelter, Magic Bees mutation)
 * have something to wake on. Registered through tags only; the looks are tinted vanilla gold ({@code client.ElectrumColors}).
 */
public final class ElectrumContent {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CastleLib.MODID);
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CastleLib.MODID);

    public static final DeferredItem<Item> INGOT = ITEMS.registerSimpleItem("electrum_ingot");
    public static final DeferredItem<Item> NUGGET = ITEMS.registerSimpleItem("electrum_nugget");
    public static final DeferredBlock<Block> BLOCK = BLOCKS.registerSimpleBlock("electrum_block",
            BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).requiresCorrectToolForDrops()
                    .strength(3.0F, 6.0F).sound(SoundType.METAL));
    public static final DeferredItem<BlockItem> BLOCK_ITEM = ITEMS.registerSimpleBlockItem(BLOCK);

    private ElectrumContent() {
    }

    public static void init(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(ElectrumContent::onTabs);
        // lq-21: the Otherside silver ores ride the content init, so CastleLib.java stays untouched.
        SilverOreContent.init(modBus);
        // part 2c2: the Purge Draught rides the same init
        PhysicContent.init(modBus);
        // part 2c4: wine and fortified wine
        WineContent.init(modBus);
    }

    private static void onTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(INGOT);
            event.accept(NUGGET);
        } else if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            event.accept(BLOCK_ITEM);
        }
    }
}
