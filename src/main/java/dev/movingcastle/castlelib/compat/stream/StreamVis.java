package dev.movingcastle.castlelib.compat.stream;

import com.leclowndu93150.thaumaturge.api.aura.AuraHelper;
import com.leclowndu93150.thaumaturge.api.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

/**
 * Vis for the stream, drawn from the land's aura only (user card A). All or nothing, and never below Thaumaturge's
 * aura-preservation floor: the same {@code AuraHelper.shouldPreserveAura} test that {@code RechargeAccess.drawFromAura}
 * makes (RechargeAccess.java:56), made before the draw and again on the chunk as it would be after it (the drain runs in a
 * transaction that is rolled back if the floor is crossed). Server thread only.
 */
public final class StreamVis {
    private static final float EPSILON = 1.0e-4F;

    private StreamVis() {
    }

    /** True when {@link #payAll} would succeed now. Charges nothing. */
    public static boolean canPay(ServerLevel level, BlockPos pos, float vis, Player player) {
        return attempt(level, pos, vis, player, false);
    }

    /** Charges {@code vis} from the chunk at {@code pos} all or nothing; false (nothing charged) when it cannot. */
    public static boolean payAll(ServerLevel level, BlockPos pos, float vis, Player player) {
        return attempt(level, pos, vis, player, true);
    }

    private static boolean attempt(ServerLevel level, BlockPos pos, float vis, Player player, boolean commit) {
        if (vis <= 0.0F) {
            return true;
        }
        if (AuraHelper.getVis(level, pos) < vis - EPSILON || AuraHelper.shouldPreserveAura(level, player, pos)) {
            return false;
        }
        try (Transaction tx = Transaction.openRoot()) {
            float taken = AuraHelper.drainVis(level, pos, vis, tx);
            if (taken < vis - EPSILON || AuraHelper.shouldPreserveAura(level, player, pos)) {
                return false;   // closing uncommitted rolls the drain back
            }
            if (commit) {
                tx.commit();
            }
            return true;
        }
    }
}
