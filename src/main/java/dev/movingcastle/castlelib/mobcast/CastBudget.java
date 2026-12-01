package dev.movingcastle.castlelib.mobcast;

import com.leclowndu93150.thaumaturge.api.aura.AuraHelper;
import com.leclowndu93150.thaumaturge.api.spell.FocusTier;
import com.leclowndu93150.thaumaturge.api.spell.Spell;
import com.leclowndu93150.thaumaturge.api.spell.SpellSummary;
import com.leclowndu93150.thaumaturge.api.spell.Spells;
import com.mojang.serialization.Codec;
import dev.movingcastle.castlelib.CastleLib;
import java.util.function.Supplier;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

/** The hidden vis buffer of a caster. Attachment castlelib:cast_budget, saved, int centivis (-1 = never set: full). */
public final class CastBudget {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, CastleLib.MODID);

    public static final Supplier<AttachmentType<Integer>> STORED = ATTACHMENTS.register("cast_budget",
            () -> AttachmentType.builder(() -> -1).serialize(Codec.INT).build());
    /** Transient per-mob casting state (goal, kit, flags, telegraph): no serializer, so never saved. */
    static final Supplier<AttachmentType<CastKits.State>> STATE = ATTACHMENTS.register("cast_state",
            () -> AttachmentType.builder(CastKits.State::new).build());

    private final Mob mob;

    private CastBudget(Mob mob) {
        this.mob = mob;
    }

    public static CastBudget of(Mob mob) {
        return new CastBudget(mob);
    }

    /** Centivis. */
    public int stored() {
        int raw = mob.getData(STORED);
        int capacity = capacity();
        return raw < 0 ? capacity : Math.min(raw, capacity);
    }

    /** Centivis, from the kit (0 with no kit). */
    public int capacity() {
        return CastKits.kitFor(mob).map(k -> k.capacity() * 100).orElse(0);
    }

    public boolean canPay(int centivis) {
        return centivis <= stored();
    }

    /** False and nothing taken if short. */
    public boolean pay(int centivis) {
        if (centivis <= 0) {
            return true;
        }
        int have = stored();
        if (have < centivis) {
            return false;
        }
        mob.setData(STORED, have - centivis);
        return true;
    }

    /** ceil(analyze(...).vis * 100) centivis, -1 if the spell is not valid. */
    public static int spellCost(Spell spell, @Nullable FocusTier tier, Level level) {
        // analyzed once per (spell, tier) and cached: the goal checks every candidate move each combat tick.
        // Cleared with the kit cache on TagsUpdatedEvent (datapack reload can change part costs).
        return COSTS.computeIfAbsent(new CostKey(spell, java.util.Optional.ofNullable(tier)), k -> {
            SpellSummary summary = Spells.analyze(spell, tier, level.registryAccess(), null);
            if (!summary.valid()) {
                return -1;
            }
            // double, minus an epsilon: 0.3f * 100 is 30.000001f, which must cost 30, not 31
            return (int) Math.ceil((double) summary.vis() * 100.0 - 1e-4);
        });
    }

    private record CostKey(Spell spell, java.util.Optional<FocusTier> tier) {}

    private static final java.util.Map<CostKey, Integer> COSTS = new java.util.concurrent.ConcurrentHashMap<>();

    static void clearCostCache() {
        COSTS.clear();
    }

    /**
     * One wand step (ItemWand refine rule): gain = min(10, room) centivis, drain gain*3/100 vis-units of aura,
     * gained = (int)(drained * 100 / 3). The goal calls this every 5 ticks while below capacity.
     */
    static void refill(Mob mob) {
        CastBudget budget = of(mob);
        int room = budget.capacity() - budget.stored();
        if (room <= 0) {
            return;
        }
        int gain = Math.min(10, room);
        float drained = AuraHelper.drainVis(mob.level(), mob.blockPosition(), gain * 3 / 100f, false);
        int gained = (int) (drained * 100 / 3);
        if (gained > 0) {
            mob.setData(STORED, budget.stored() + gained);
        }
    }
}
