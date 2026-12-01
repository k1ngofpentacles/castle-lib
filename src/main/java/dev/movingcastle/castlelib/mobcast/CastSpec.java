package dev.movingcastle.castlelib.mobcast;

import com.leclowndu93150.thaumaturge.api.spell.FocusTier;
import com.leclowndu93150.thaumaturge.api.spell.Spell;
import com.leclowndu93150.thaumaturge.api.spell.Spells;
import com.leclowndu93150.thaumaturge.api.spell.cast.SpellTarget;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in move type castlelib:cast: one host cast through {@code Spells.cast} with
 * {@code SpellTarget.originTowards(target eyes)}.
 * JSON: {"type": "castlelib:cast", "preset": "&lt;ns&gt;:&lt;id&gt;"} or {"type": "castlelib:cast", "spell": {...}}, "power" default 1.
 */
public record CastSpec(Either<ResourceKey<Spell>, Spell> spell, float power) implements MoveSpec {
    /** PROVISIONAL(castlelib-cast-telegraph): the telegraph length of a plain cast, in ticks. */
    static final int TELEGRAPH_TICKS = 10;
    /** PROVISIONAL(castlelib-cast-colour): the telegraph colour of a plain cast. */
    static final int COLOUR = 0x9966FF;

    public static final MapCodec<CastSpec> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.mapEither(
                    ResourceKey.codec(CastRegistries.MOB_SPELL_KEY).fieldOf("preset"),
                    Spell.CODEC.fieldOf("spell")).forGetter(CastSpec::spell),
            Codec.FLOAT.optionalFieldOf("power", 1f).forGetter(CastSpec::power)
    ).apply(i, CastSpec::new));

    public static final DeferredHolder<CastMoveType<?>, Type> TYPE =
            CastRegistries.MOVE_REGISTER.register("cast", Type::new);

    @Override
    public CastMoveType<?> type() {
        return TYPE.get();
    }

    /** The spell to cast, or null if a preset id is not in the level's {@code castlelib:mob_spell} registry. */
    @Nullable
    Spell resolve(Mob mob) {
        return spell.map(
                key -> mob.level().registryAccess().registry(CastRegistries.MOB_SPELL_KEY).map(r -> r.get(key)).orElse(null),
                direct -> direct);
    }

    @Nullable
    static FocusTier tierOf(Mob mob) {
        Optional<CastingKit> kit = CastKits.kitFor(mob);
        if (kit.isEmpty()) {
            return null;
        }
        Item item = BuiltInRegistries.ITEM.get(kit.get().tier());
        return item.builtInRegistryHolder().getData(FocusTier.DATA_MAP);
    }

    public static final class Type implements CastMoveType<CastSpec> {
        @Override
        public MapCodec<CastSpec> codec() {
            return CODEC;
        }

        @Override
        public boolean canRun(Mob mob, CastSpec spec, LivingEntity target) {
            return costCentivis(mob, spec) >= 0;
        }

        @Override
        public int telegraphTicks(CastSpec spec) {
            return TELEGRAPH_TICKS;
        }

        /** The spell's cost at the kit's tier; -1 if the spell is missing or not valid. */
        @Override
        public int costCentivis(Mob mob, CastSpec spec) {
            Spell spell = spec.resolve(mob);
            if (spell == null) {
                return -1;
            }
            return CastBudget.spellCost(spell, tierOf(mob), mob.level());
        }

        @Override
        public int colour(Mob mob, CastSpec spec) {
            return COLOUR;
        }

        @Override
        public void run(Mob mob, CastSpec spec, LivingEntity target, CastBudget budget) {
            Spell spell = spec.resolve(mob);
            if (spell == null) {
                return;
            }
            int cost = CastBudget.spellCost(spell, tierOf(mob), mob.level());
            if (cost < 0 || !budget.pay(cost)) {
                return;
            }
            Spells.cast(mob, ItemStack.EMPTY, spell, List.of(SpellTarget.originTowards(mob, target.getEyePosition())), spec.power());
        }
    }
}
