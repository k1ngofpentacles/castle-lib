package dev.movingcastle.castlelib.mobcast;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/** A kind of move. Registered in the NeoForge registry castlelib:cast_move_type ({@link CastRegistries#MOVE_TYPES}). */
public interface CastMoveType<S extends MoveSpec> {
    /** The move's own fields, beside the common ones. */
    MapCodec<S> codec();

    default boolean canRun(Mob mob, S spec, LivingEntity target) {
        return true;
    }

    /** 0 = no telegraph; the kit's {@code telegraph} overrides it. */
    int telegraphTicks(S spec);

    /** What run() will take from the budget; 0 = free. */
    int costCentivis(Mob mob, S spec);

    /** The telegraph colour (RGB). */
    default int colour(Mob mob, S spec) {
        return 0x9966FF;
    }

    /** Pays through {@code budget.pay(...)} itself. */
    void run(Mob mob, S spec, LivingEntity target, CastBudget budget);
}
