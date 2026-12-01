package dev.movingcastle.castlelib.mobcast;

import com.leclowndu93150.thaumaturge.api.spell.Spell;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import dev.movingcastle.castlelib.CastleLib;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DataPackRegistryEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;

/** The registries of the mob casting API. Wired from {@code CastleLib}'s constructor. */
public final class CastRegistries {
    private CastRegistries() {}

    public static final ResourceKey<Registry<CastMoveType<?>>> MOVE_TYPE_KEY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "cast_move_type"));
    public static final ResourceKey<Registry<CastConditionType<?>>> CONDITION_TYPE_KEY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "cast_condition_type"));
    public static final ResourceKey<Registry<CastingKit>> KIT_KEY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "casting_kit"));
    public static final ResourceKey<Registry<Spell>> MOB_SPELL_KEY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "mob_spell"));

    /** castlelib:cast_move_type. */
    public static final Registry<CastMoveType<?>> MOVE_TYPES = new RegistryBuilder<>(MOVE_TYPE_KEY).sync(true).create();
    /** castlelib:cast_condition_type. */
    public static final Registry<CastConditionType<?>> CONDITION_TYPES = new RegistryBuilder<>(CONDITION_TYPE_KEY).sync(true).create();

    public static final DeferredRegister<CastMoveType<?>> MOVE_REGISTER = DeferredRegister.create(MOVE_TYPE_KEY, CastleLib.MODID);
    public static final DeferredRegister<CastConditionType<?>> CONDITION_REGISTER = DeferredRegister.create(CONDITION_TYPE_KEY, CastleLib.MODID);

    /** Dispatch on {@code type}; the move's own fields sit beside the common ones. */
    @SuppressWarnings("unchecked")
    public static final MapCodec<MoveSpec> MOVE_SPEC_CODEC = MOVE_TYPES.byNameCodec()
            .dispatchMap(MoveSpec::type, t -> (MapCodec<MoveSpec>) (MapCodec<?>) t.codec());

    @SuppressWarnings("unchecked")
    public static final Codec<CastCondition> CONDITION_CODEC = CONDITION_TYPES.byNameCodec()
            .<CastCondition>dispatch(CastCondition::type, t -> (MapCodec<CastCondition>) (MapCodec<?>) t.codec());

    public static void init(IEventBus modBus) {
        modBus.addListener(CastRegistries::onNewRegistry);
        modBus.addListener(CastRegistries::onNewDataRegistry);
        modBus.addListener(TelegraphPayload::register);
        MOVE_REGISTER.register(modBus);
        CONDITION_REGISTER.register(modBus);
        CastBudget.ATTACHMENTS.register(modBus);
        // Touch the holder classes so their registrations are queued before the register events fire.
        CastConditions.TARGET_WITHIN.getId();
        CastSpec.TYPE.getId();
    }

    private static void onNewRegistry(NewRegistryEvent event) {
        event.register(MOVE_TYPES);
        event.register(CONDITION_TYPES);
    }

    private static void onNewDataRegistry(DataPackRegistryEvent.NewRegistry event) {
        event.dataPackRegistry(KIT_KEY, CastingKit.CODEC, CastingKit.CODEC);
        event.dataPackRegistry(MOB_SPELL_KEY, Spell.CODEC, Spell.CODEC);
    }
}
