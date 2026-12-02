package dev.movingcastle.castlelib.content;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.feature.CastleLibFeatures;
import dev.movingcastle.castlelib.feature.Feature;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Electrum (0.5.0): an ingot, a nugget and a block, so the pack's electrum recipes (Forestry smelter, Magic Bees mutation)
 * have something to wake on. Registered through tags only; the looks are tinted vanilla gold ({@code client.ElectrumColors}).
 *
 * <p>Split S1b: registered only when {@link Feature#ELECTRUM} is requested ({@code CastleLibFeatures.require}); the holders
 * below stay unbound otherwise. Registration runs from the first {@code RegisterEvent} ({@link #register}).
 */
public final class ElectrumContent {
    public static final DeferredItem<Item> INGOT = DeferredItem.createItem(id("electrum_ingot"));
    public static final DeferredItem<Item> NUGGET = DeferredItem.createItem(id("electrum_nugget"));
    public static final DeferredBlock<Block> BLOCK = DeferredBlock.createBlock(id("electrum_block"));
    public static final DeferredItem<BlockItem> BLOCK_ITEM = DeferredItem.createItem(id("electrum_block"));

    private ElectrumContent() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, path);
    }

    /** Called from the registry event handler of {@code CastleLibFeatures} when electrum is enabled. */
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, helper -> helper.register(id("electrum_block"), new Block(
                BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).requiresCorrectToolForDrops()
                        .strength(3.0F, 6.0F).sound(SoundType.METAL))));
        event.register(Registries.ITEM, helper -> {
            helper.register(id("electrum_ingot"), new Item(new Item.Properties()));
            helper.register(id("electrum_nugget"), new Item(new Item.Properties()));
            helper.register(id("electrum_block"), new BlockItem(BLOCK.get(), new Item.Properties()));
        });
    }

    /** Always-on, one-shot listener: it adds nothing unless electrum is enabled. */
    public static void initTabs(IEventBus modBus) {
        modBus.addListener(ElectrumContent::onTabs);
    }

    private static void onTabs(BuildCreativeModeTabContentsEvent event) {
        if (!CastleLibFeatures.enabled(Feature.ELECTRUM)) {
            return;
        }
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            event.accept(INGOT);
            event.accept(NUGGET);
        } else if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            event.accept(BLOCK_ITEM);
        }
    }
}
