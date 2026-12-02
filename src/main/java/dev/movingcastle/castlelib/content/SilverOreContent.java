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
import net.neoforged.neoforge.registries.DeferredRegister;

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
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CastleLib.MODID);
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CastleLib.MODID);

    /** Deeper Darker's sculk stone sound events by id, resolved when played; vanilla stone sounds when it is absent. */
    private static final SoundType SCULK_STONE_SOUND = new DeferredSoundType(1.0F, 1.0F,
            dd("block.sculk_stone.break", SoundEvents.STONE_BREAK), dd("block.sculk_stone.step", SoundEvents.STONE_STEP),
            dd("block.sculk_stone.place", SoundEvents.STONE_PLACE), dd("block.sculk_stone.hit", SoundEvents.STONE_HIT),
            dd("block.sculk_stone.fall", SoundEvents.STONE_FALL));

    public static final DeferredBlock<DropExperienceBlock> SCULK_STONE_SILVER_ORE = BLOCKS.register("sculk_stone_silver_ore",
            () -> new DropExperienceBlock(ConstantInt.of(0), BlockBehaviour.Properties.ofFullCopy(Blocks.STONE)
                    .sound(SCULK_STONE_SOUND).mapColor(MapColor.COLOR_CYAN).requiresCorrectToolForDrops()));
    public static final DeferredBlock<DropExperienceBlock> GLOOMSLATE_SILVER_ORE = BLOCKS.register("gloomslate_silver_ore",
            () -> new DropExperienceBlock(ConstantInt.of(0), BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE)
                    .strength(2.5F, 4.5F).mapColor(MapColor.TERRACOTTA_BROWN).requiresCorrectToolForDrops()));
    public static final DeferredItem<BlockItem> SCULK_STONE_SILVER_ORE_ITEM = ITEMS.registerSimpleBlockItem(SCULK_STONE_SILVER_ORE);
    public static final DeferredItem<BlockItem> GLOOMSLATE_SILVER_ORE_ITEM = ITEMS.registerSimpleBlockItem(GLOOMSLATE_SILVER_ORE);

    private SilverOreContent() {
    }

    private static Supplier<SoundEvent> dd(String path, SoundEvent fallback) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("deeperdarker", path);
        return () -> BuiltInRegistries.SOUND_EVENT.getOptional(id).orElse(fallback);
    }

    public static void init(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(SilverOreContent::onTabs);
    }

    private static void onTabs(BuildCreativeModeTabContentsEvent event) {
        // Without Deeper Darker the ores never generate and their base texture is missing: keep them out of the tab (lq-21 triage).
        if (event.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS && net.neoforged.fml.ModList.get().isLoaded("deeperdarker")) {
            event.accept(SCULK_STONE_SILVER_ORE_ITEM);
            event.accept(GLOOMSLATE_SILVER_ORE_ITEM);
        }
    }
}
