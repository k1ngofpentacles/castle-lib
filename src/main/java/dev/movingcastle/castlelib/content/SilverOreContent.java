package dev.movingcastle.castlelib.content;

import dev.movingcastle.castlelib.CastleLib;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.DeferredSoundType;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;

/**
 * Silver ore on the Otherside (lq-21, user 2026-12-01): sculk-stone and gloomslate silver ore. Both drop The Silver Age's
 * raw silver (loot tables by {@code tools/gen_silver_ore.py}) and are placed by our own biome modifier on the four Otherside
 * biomes, only when Deeper Darker is loaded (data conditions). No class of either mod is referenced here.
 *
 * <p>Properties mirror Deeper Darker 1.4.1's own ores, which are {@code DropExperienceBlock(ConstantInt.of(0),
 * Properties.ofFullCopy(<their stone>))} (read from {@code DDBlocks.class}): sculk stone = a full copy of vanilla stone,
 * Deeper Darker's sculk stone sounds, cyan map colour, needs the right tool; gloomslate = a full copy of deepslate with
 * strength 2.5/4.5, terracotta-brown map colour, needs the right tool. XP 0, as The Silver Age's own silver ores
 * ({@code ConstantInt.of(0)} in its {@code ModBlocks.class}).
 */
public final class SilverOreContent {
    /** Deeper Darker's sculk stone sound events by id, resolved when played; vanilla stone sounds when it is absent. */
    private static final SoundType SCULK_STONE_SOUND = new DeferredSoundType(1.0F, 1.0F,
            dd("block.sculk_stone.break", SoundEvents.STONE_BREAK), dd("block.sculk_stone.step", SoundEvents.STONE_STEP),
            dd("block.sculk_stone.place", SoundEvents.STONE_PLACE), dd("block.sculk_stone.hit", SoundEvents.STONE_HIT),
            dd("block.sculk_stone.fall", SoundEvents.STONE_FALL));

    // Split S1b: holders only; the entries are registered from the first RegisterEvent when SILVER_ORES is requested.
    public static final DeferredBlock<DropExperienceBlock> SCULK_STONE_SILVER_ORE = DeferredBlock.createBlock(id("sculk_stone_silver_ore"));
    public static final DeferredBlock<DropExperienceBlock> GLOOMSLATE_SILVER_ORE = DeferredBlock.createBlock(id("gloomslate_silver_ore"));
    public static final DeferredItem<BlockItem> SCULK_STONE_SILVER_ORE_ITEM = DeferredItem.createItem(id("sculk_stone_silver_ore"));
    public static final DeferredItem<BlockItem> GLOOMSLATE_SILVER_ORE_ITEM = DeferredItem.createItem(id("gloomslate_silver_ore"));

    private SilverOreContent() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, path);
    }

    /** Called from the registry event handler of {@code CastleLibFeatures} when silver ores are enabled. */
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, helper -> {
            helper.register(id("sculk_stone_silver_ore"), new DropExperienceBlock(ConstantInt.of(0),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.STONE).sound(SCULK_STONE_SOUND)
                            .mapColor(MapColor.COLOR_CYAN).requiresCorrectToolForDrops()));
            helper.register(id("gloomslate_silver_ore"), new DropExperienceBlock(ConstantInt.of(0),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE).strength(2.5F, 4.5F)
                            .mapColor(MapColor.TERRACOTTA_BROWN).requiresCorrectToolForDrops()));
        });
        event.register(Registries.ITEM, helper -> {
            helper.register(id("sculk_stone_silver_ore"), new BlockItem(SCULK_STONE_SILVER_ORE.get(), new Item.Properties()));
            helper.register(id("gloomslate_silver_ore"), new BlockItem(GLOOMSLATE_SILVER_ORE.get(), new Item.Properties()));
        });
    }

    private static Supplier<SoundEvent> dd(String path, SoundEvent fallback) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("deeperdarker", path);
        return () -> BuiltInRegistries.SOUND_EVENT.getOptional(id).orElse(fallback);
    }

    /** Always-on, one-shot listener: it adds nothing unless silver ores are enabled. */
    public static void initTabs(IEventBus modBus) {
        modBus.addListener(SilverOreContent::onTabs);
    }

    private static void onTabs(BuildCreativeModeTabContentsEvent event) {
        if (!dev.movingcastle.castlelib.feature.CastleLibFeatures.enabled(dev.movingcastle.castlelib.feature.Feature.SILVER_ORES)) {
            return;
        }
        // Without Deeper Darker the ores never generate and their base texture is missing: keep them out of the tab (lq-21 triage).
        if (event.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS && net.neoforged.fml.ModList.get().isLoaded("deeperdarker")) {
            event.accept(SCULK_STONE_SILVER_ORE_ITEM);
            event.accept(GLOOMSLATE_SILVER_ORE_ITEM);
        }
    }
}
