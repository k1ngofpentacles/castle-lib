package dev.movingcastle.castlelib.mobcast;

import dev.movingcastle.castlelib.CastleLib;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

/** Kit lookup, attaching the goal, the loadout, flags and triggers. */
public final class CastKits {
    private CastKits() {}

    public static final ResourceLocation HURT = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "hurt");
    public static final ResourceLocation MOVE_DONE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "move_done");

    /** Per-mob transient state. Never saved. */
    static final class State {
        @Nullable CastKitGoal goal;
        @Nullable ResourceKey<CastingKit> explicitKit;
        final Set<String> flags = new HashSet<>();
    }

    /** The per-mob state, from the unsaved attachment {@code castlelib:cast_state} (CastBudget.STATE): it lives and dies
     *  with the entity. A WeakHashMap keyed by the mob leaked every caster, since the goals in the value hold the mob. */
    @Nullable
    private static State get(Mob mob) {
        return mob.hasData(CastBudget.STATE) ? mob.getData(CastBudget.STATE) : null;
    }

    /** EntityType to the first kit key (sorted by id) that lists it. Cleared on TagsUpdatedEvent. */
    private static final Map<EntityType<?>, Optional<ResourceKey<CastingKit>>> KIT_BY_TYPE = new ConcurrentHashMap<>();

    static void clearCache() {
        KIT_BY_TYPE.clear();
        CastBudget.clearCostCache();
    }

    @Nullable
    static State stateOf(Mob mob) {
        return get(mob);
    }

    private static Optional<ResourceKey<CastingKit>> keyFor(Mob mob, Registry<CastingKit> registry) {
        Optional<ResourceKey<CastingKit>> cached = KIT_BY_TYPE.get(mob.getType());
        if (cached != null) {
            return cached;
        }
        Optional<ResourceKey<CastingKit>> found = registry.entrySet().stream()
                .sorted(Map.Entry.comparingByKey((a, b) -> a.location().compareTo(b.location())))
                .filter(e -> e.getValue().entities().contains(mob.getType().builtInRegistryHolder()))
                .map(Map.Entry::getKey)
                .findFirst();
        KIT_BY_TYPE.put(mob.getType(), found);
        return found;
    }

    /** The kit this mob was attached with, else the first kit (sorted by id) whose {@code entities} contain its type. */
    public static Optional<CastingKit> kitFor(Mob mob) {
        Optional<Registry<CastingKit>> registry = mob.level().registryAccess().registry(CastRegistries.KIT_KEY);
        if (registry.isEmpty()) {
            return Optional.empty();
        }
        State state = get(mob);
        if (state != null && state.explicitKit != null) {
            return Optional.ofNullable(registry.get().get(state.explicitKit));
        }
        return keyFor(mob, registry.get()).flatMap(k -> Optional.ofNullable(registry.get().get(k)));
    }

    /** Kit by entity type; no kit means no-op; a second call adds no second goal. */
    public static void attach(Mob mob) {
        Optional<Registry<CastingKit>> registry = mob.level().registryAccess().registry(CastRegistries.KIT_KEY);
        if (registry.isEmpty()) {
            return;
        }
        Optional<ResourceKey<CastingKit>> key = keyFor(mob, registry.get());
        key.ifPresent(k -> attach(mob, k, MobCastTuning.GOAL_PRIORITY));
    }

    public static void attach(Mob mob, ResourceKey<CastingKit> kit, int goalPriority) {
        {
            State state = mob.getData(CastBudget.STATE);
            if (state.goal != null) {
                return;
            }
            state.explicitKit = kit;
            state.goal = new CastKitGoal(mob);
            mob.goalSelector.addGoal(goalPriority, state.goal);
            // flagless: refills while fighting and for a while after, without holding MOVE/LOOK
            mob.goalSelector.addGoal(goalPriority, new CastRefillGoal(mob));
        }
    }

    /** What the kit gives the caster; empty with no kit. Move types read the bracelet and instrument here. */
    public static Loadout loadout(Mob mob) {
        return kitFor(mob).map(CastingKit::loadout).orElse(Loadout.EMPTY);
    }

    /** Fills the main and off hands from the kit when both are empty. finalizeSpawn calls it. */
    public static void equip(Mob mob) {
        if (!mob.getMainHandItem().isEmpty() || !mob.getOffhandItem().isEmpty()) {
            return;
        }
        Loadout loadout = loadout(mob);
        loadout.main().ifPresent(s -> mob.setItemSlot(EquipmentSlot.MAINHAND, s.copy()));
        loadout.off().ifPresent(s -> mob.setItemSlot(EquipmentSlot.OFFHAND, s.copy()));
    }

    /** Opens a pending {@code then} whose trigger matches. */
    public static void fire(Mob mob, ResourceLocation trigger) {
        State state = get(mob);
        if (state != null && state.goal != null) {
            state.goal.onTrigger(trigger);
        }
    }

    public static void setFlag(Mob mob, String flag, boolean on) {
        if (on) {
            {
                mob.getData(CastBudget.STATE).flags.add(flag);
            }
        } else {
            State state = get(mob);
            if (state != null) {
                state.flags.remove(flag);
            }
        }
    }

    public static boolean hasFlag(Mob mob, String flag) {
        State state = get(mob);
        return state != null && state.flags.contains(flag);
    }

    public static boolean telegraphPending(Mob mob) {
        State state = get(mob);
        return state != null && state.goal != null && state.goal.telegraphPending();
    }

    /** Damage taken: cancel a pending telegraph, then fire castlelib:hurt. Only for mobs with state. */
    static void onHurt(Mob mob) {
        State state = get(mob);
        if (state == null || state.goal == null) {
            return;
        }
        state.goal.cancelTelegraph();
        fire(mob, HURT);
    }
}
