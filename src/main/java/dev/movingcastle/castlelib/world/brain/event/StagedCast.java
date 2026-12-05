package dev.movingcastle.castlelib.world.brain.event;

import dev.movingcastle.castlelib.world.brain.BrainClock;
import dev.movingcastle.castlelib.world.brain.BrainIndex;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * A cast spread over several runs (part 1f). Stage 1 collects the ids of the chunk lists around a centre (a few lists per run),
 * stage 2 checks {@link #CHECK_PER_RUN} ids per run, the last run sorts and builds the result. A cast that is refused before it
 * starts (the alarmed animal is gone) is given as {@code early} and finishes at once.
 */
abstract class StagedCast implements EventKind.CastJob {
    /** PROVISIONAL(wb-18): ids looked at per check run. */
    static final int CHECK_PER_RUN = 16;
    /** PROVISIONAL(wb-18): chunk lists looked at per collect run (an empty one costs one hash lookup). */
    static final int LISTS_PER_RUN = 8;
    /** PROVISIONAL(wb-18b): ids copied per collect run (lq-311 p2a3); a chunk list longer than this is read over several runs. */
    static final int COLLECT_IDS_PER_RUN = 128;

    protected final ServerLevel level;
    private final int cx;
    private final int cz;
    private final int radius;
    private final IntArrayList ids = new IntArrayList();
    private int listCursor;
    /** The copy of the chunk list being read and how far it is read (null between lists). */
    private int[] chunkIds;
    private int chunkPos;
    private int idCursor;
    private final int lists;
    private EventCast result;
    private boolean checking;

    StagedCast(ServerLevel level, int cx, int cz, int chunkRadius, @Nullable EventCast early) {
        this.level = level;
        this.cx = cx;
        this.cz = cz;
        this.radius = chunkRadius;
        int side = 2 * chunkRadius + 1;
        this.lists = side * side;
        this.result = early;
    }

    /** Checks one candidate id; remembers what the finish step needs. Must not change the world. */
    abstract void check(int id);

    /**
     * One run of the finish: sorts and builds the result from what the checks remembered. Returns null while more runs are
     * needed (each run stays small), the result on the last one.
     */
    @Nullable
    abstract EventCast finishStep();

    @Override
    public final boolean step() {
        if (result != null) {
            return true;
        }
        boolean timed = BrainClock.stageTiming();
        long t0 = timed ? System.nanoTime() : 0L;
        long k0 = timed ? BrainClock.stageClock() : 0L;
        if (!checking) {
            // lq-311 p2a3: bounded by ids copied (and by lists looked at), resumable inside a chunk's list; no purge here, the check
            // drops the stale ids it finds
            int side = 2 * radius + 1;
            int budget = COLLECT_IDS_PER_RUN;
            int looked = 0;
            while (budget > 0 && looked < LISTS_PER_RUN && listCursor < lists) {
                if (chunkIds == null) {
                    int dx = listCursor / side - radius;
                    int dz = listCursor % side - radius;
                    chunkIds = BrainIndex.snapshotIn(level, ChunkPos.asLong(cx + dx, cz + dz));
                    chunkPos = 0;
                    looked++;
                }
                int n = Math.min(budget, chunkIds.length - chunkPos);
                if (n > 0) {
                    ids.addElements(ids.size(), chunkIds, chunkPos, n);
                    chunkPos += n;
                    budget -= n;
                }
                if (chunkPos >= chunkIds.length) {
                    chunkIds = null;
                    listCursor++;
                }
            }
            if (listCursor >= lists) {
                checking = true;
            }
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.CAST_COLLECT, System.nanoTime() - t0, k0);
            }
            return false;
        }
        if (idCursor < ids.size()) {
            int end = Math.min(ids.size(), idCursor + CHECK_PER_RUN);
            for (; idCursor < end; idCursor++) {
                check(ids.getInt(idCursor));
            }
            if (timed) {
                BrainClock.recordStage(BrainClock.Stage.CAST_CHECK, System.nanoTime() - t0, k0);
            }
            return false;
        }
        result = finishStep();
        if (timed) {
            BrainClock.recordStage(BrainClock.Stage.CAST_FINISH, System.nanoTime() - t0, k0);
        }
        return result != null;
    }

    @Override
    public final EventCast result() {
        return result;
    }
}
