package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;

/**
 * Smooth joints part 6 (spec section 7 rule 3): which players get seat values. Only the {@code nearest} players within
 * {@code within_blocks}; both limits fade over the last {@code fade_blocks} (the distance one, and the count one: a player
 * nearer than the first one left out by less than the fade is faded by that margin). Pure; the callers keep the distances
 * in a reused array.
 */
public final class RigSeatRange {
    private RigSeatRange() {
    }

    /**
     * The weight 0..1 of the player at {@code dist} among the distances {@code dists[0..n)} (the player itself is one of
     * them, at index {@code self}). Rank = how many players are nearer (ties broken by index). Allocation free.
     */
    public static float weight(float[] dists, int n, int self, RigJoints.SeatPlayers cfg) {
        float d = dists[self];
        float w = fade(cfg.withinBlocks() - d, cfg.fadeBlocks());
        if (w <= 0F) return 0F;
        int rank = 0;
        for (int i = 0; i < n; i++) {
            if (i != self && (dists[i] < d || (dists[i] == d && i < self))) rank++;
        }
        int k = cfg.nearest();
        if (rank >= k) return 0F;
        // the distance of the player ranked just outside the count (the (k+1)-th nearest), if any: our margin to it
        if (n > k) {
            float next = Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (i == self) continue;
                boolean outside = dists[i] > d || (dists[i] == d && i > self);
                if (!outside) continue;
                // among the ones farther than us, the nearest is our successor in rank; we need the (k+1)-th overall
                // (the first outside the count): count players nearer than it
                int r = 0;
                for (int j = 0; j < n; j++) {
                    if (j != i && (dists[j] < dists[i] || (dists[j] == dists[i] && j < i))) r++;
                }
                if (r == k && dists[i] < next) next = dists[i];
            }
            if (next != Float.MAX_VALUE) w = Math.min(w, fade(next - d, cfg.fadeBlocks()));
        }
        return w;
    }

    /** 0 at margin 0, 1 at {@code fade} or more. */
    static float fade(float margin, float fade) {
        if (margin <= 0F) return 0F;
        if (fade <= 0F || margin >= fade) return 1F;
        return margin / fade;
    }
}
