package dev.movingcastle.castlelib.content;

import com.mojang.serialization.Codec;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.consume.WineBottleItem;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Wine and fortified wine (physiology part 2c4, §9.9; user B2x-B2z): two fluids with their liquid blocks and buckets, and two
 * four-swig bottles. Inited from {@link ElectrumContent#init} beside {@link PhysicContent}, so {@code CastleLib.java} stays
 * untouched. Data (models, blockstates, lang, recipes, consumable rows) by {@code tools/gen_wine.py} and
 * {@code tools/gen_consumables.py}; the tints by {@code client/PhysicColors} and {@code client/WineFluidClient}. The textures
 * are vanilla water's by reference, tinted; no sprite of our own.
 */
public final class WineContent {
    /** A bottle holds 4 glasses (design §9.9, mechanical reading of the brief); a stack with no component counts as full. */
    public static final int SWIGS_FULL = 4;

    public static final DeferredRegister<FluidType> FLUID_TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, CastleLib.MODID);
    public static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, CastleLib.MODID);
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CastleLib.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CastleLib.MODID);
    public static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, CastleLib.MODID);

    /** Swigs left in a bottle ({@code castlelib:swigs}); absent means {@link #SWIGS_FULL}. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> SWIGS =
            COMPONENTS.register("swigs", () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.intRange(1, SWIGS_FULL)).networkSynchronized(ByteBufCodecs.VAR_INT).build());

    // ---- wine ----
    public static final DeferredHolder<FluidType, FluidType> WINE_TYPE = FLUID_TYPES.register("wine", WineContent::type);
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> WINE =
            FLUIDS.register("wine", () -> new BaseFlowingFluid.Source(WineContent.WINE_PROPS));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> WINE_FLOWING =
            FLUIDS.register("flowing_wine", () -> new BaseFlowingFluid.Flowing(WineContent.WINE_PROPS));
    public static final DeferredBlock<LiquidBlock> WINE_BLOCK = BLOCKS.register("wine",
            () -> new LiquidBlock(WineContent.WINE.get(), BlockBehaviour.Properties.ofFullCopy(Blocks.WATER)));
    public static final DeferredItem<BucketItem> WINE_BUCKET = ITEMS.register("wine_bucket",
            () -> new BucketItem(WineContent.WINE.get(), new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));
    public static final DeferredItem<WineBottleItem> WINE_BOTTLE = ITEMS.registerItem("wine_bottle",
            WineBottleItem::new, new Item.Properties().stacksTo(1));

    // ---- fortified wine ----
    public static final DeferredHolder<FluidType, FluidType> FORTIFIED_TYPE =
            FLUID_TYPES.register("fortified_wine", WineContent::type);
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> FORTIFIED =
            FLUIDS.register("fortified_wine", () -> new BaseFlowingFluid.Source(WineContent.FORTIFIED_PROPS));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> FORTIFIED_FLOWING =
            FLUIDS.register("flowing_fortified_wine", () -> new BaseFlowingFluid.Flowing(WineContent.FORTIFIED_PROPS));
    public static final DeferredBlock<LiquidBlock> FORTIFIED_BLOCK = BLOCKS.register("fortified_wine",
            () -> new LiquidBlock(WineContent.FORTIFIED.get(), BlockBehaviour.Properties.ofFullCopy(Blocks.WATER)));
    public static final DeferredItem<BucketItem> FORTIFIED_BUCKET = ITEMS.register("fortified_wine_bucket",
            () -> new BucketItem(WineContent.FORTIFIED.get(), new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));
    public static final DeferredItem<WineBottleItem> FORTIFIED_BOTTLE = ITEMS.registerItem("fortified_wine_bottle",
            WineBottleItem::new, new Item.Properties().stacksTo(1));

    public static final BaseFlowingFluid.Properties WINE_PROPS =
            new BaseFlowingFluid.Properties(WINE_TYPE, WINE, WINE_FLOWING).block(WINE_BLOCK).bucket(WINE_BUCKET);
    public static final BaseFlowingFluid.Properties FORTIFIED_PROPS =
            new BaseFlowingFluid.Properties(FORTIFIED_TYPE, FORTIFIED, FORTIFIED_FLOWING)
                    .block(FORTIFIED_BLOCK).bucket(FORTIFIED_BUCKET);

    private WineContent() {
    }

    private static FluidType type() {
        return new FluidType(FluidType.Properties.create()
                .sound(SoundActions.BUCKET_FILL, SoundEvents.BUCKET_FILL)
                .sound(SoundActions.BUCKET_EMPTY, SoundEvents.BUCKET_EMPTY)
                .canHydrate(true));
    }

    public static void init(IEventBus modBus) {
        COMPONENTS.register(modBus);
        FLUID_TYPES.register(modBus);
        FLUIDS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(WineContent::onTabs);
    }

    private static void onTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) {
            event.accept(WINE_BOTTLE);
            event.accept(FORTIFIED_BOTTLE);
        } else if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(WINE_BUCKET);
            event.accept(FORTIFIED_BUCKET);
        }
    }
}
