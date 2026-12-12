package dev.movingcastle.castlelib.rig;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Castle Lib 0.9.6.5, PROVISIONAL(eye-floor-clear) (combat executive, the tumbling-view order, point 4): in a flagged roll the own camera takes the drawn head's
 * orientation and the eye can go under a floor (the 0.9.6.2 probe: look mode, eye down to -1.95 world px, near plane to -2.62 px). The eye is pulled so that the
 * whole near plane (its four corners {@link #NEAR} ahead of the eye along the camera's forward, sized by the field of view and the window's aspect) and the eye
 * point itself stay out of solid collision shapes (slabs, stairs, snow layers count, not whole blocks), along the surface normal of what they would enter: up out
 * of a floor, down out of a ceiling, sideways out of a wall. The smallest move that clears, found per direction by walking the collision boxes.
 *
 * <p>Pure of any client class (common code, testable on the server). One scratch set: a single thread at a time (the client thread, or a test). Allocation
 * free on the cheap path (no collision shape within reach of the near plane: nearly always); the box walk allocates only when a shape is that close.
 */
public final class RigEyeFloor {
    /** The camera's near plane distance, blocks. */
    public static final double NEAR = RigEyeWall.NEAR;
    /** PROVISIONAL(eye-floor-clear): how far past the surface the near plane is put, blocks (0.03 world px), so rounding never leaves a corner on it. */
    public static final double MARGIN = 0.002;
    /**
     * PROVISIONAL(eye-floor-clear): the plane is sized for the REAL projection field of view (the last {@code ViewportEvent.ComputeFov} value, which already
     * holds sprint, Speed, water and the like: step B review 1) times this small margin (the value is the last frame's; hurt tilt and bob roll the view a little).
     */
    public static final double FOV_SAFETY = 1.05;
    /** Passes of the clear loop (each pushes out of the worst corner; a push can bring another corner in). */
    public static final int MAX_ITER = 4;
    /** The longest walk out of a shape in one direction, blocks; further counts as no way out that way. */
    public static final double SCAN_LIMIT = 1.0;
    /** The span the eased release is measured against (as {@link RigEyeWall#smooth}'s maxLen), blocks. */
    public static final double RELEASE_SPAN = 0.1;

    private static final double EPS = 1.0E-7;
    private static final double OUT = 1.0E-6;
    private static final double INF = Double.POSITIVE_INFINITY;

    /** The points tested: the eye, the plane's centre, its four corners and its four edge midpoints (step B review 5: the midpoints narrow the gap at block edges). */
    private static final int POINTS = 10;
    private static final double[] OFF = new double[POINTS * 3]; // the points relative to the eye
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static final Probe PROBE = new Probe();

    private RigEyeFloor() {
    }

    /** Half the near plane's height for the vertical field of view {@code fovDeg} degrees of the projection (with {@link #FOV_SAFETY}). */
    public static double halfHeight(double fovDeg) {
        double f = Math.min(170.0, Math.max(10.0, fovDeg * FOV_SAFETY));
        return NEAR * Math.tan(Math.toRadians(f) * 0.5);
    }

    /**
     * The wall pull-back's target along {@code (fx, fy, fz)} (a unit direction: the look, or during a flagged roll the camera's own forward): the same cast as the
     * part 3 pull-back ({@link RigEyeWall#reach} from the head's axis, {@code maxLen} behind the face eye) as {@code maxLen - reach}, blocks.
     */
    public static double wallTarget(BlockGetter level, Entity ctx, double ex, double ey, double ez, double fx, double fy, double fz, double maxLen) {
        double reach = RigEyeWall.reach(level, ctx, ex - fx * maxLen, ey - fy * maxLen, ez - fz * maxLen, fx, fy, fz, maxLen);
        return maxLen - reach;
    }

    /**
     * The displacement into {@code out} (x, y, z, blocks) that takes the eye at {@code (ex, ey, ez)} and the near plane out of solid collision shapes.
     * {@code axes} holds the camera's unit forward (0-2), up (3-5) and left (6-8). {@code halfW}/{@code halfH}: half the near plane's size. Returns true when
     * the displacement is not zero.
     */
    public static boolean clear(BlockGetter level, double ex, double ey, double ez, double[] axes, double halfW, double halfH, double[] out) {
        out[0] = out[1] = out[2] = 0.0;
        // the ten points relative to the eye: the eye (0), the plane's centre (1), its four corners (2-5) and its four edge midpoints (6-9)
        for (int k = 0; k < 3; k++) {
            OFF[k] = 0.0;
            double c = axes[k] * NEAR;
            OFF[3 + k] = c;
            for (int q = 0; q < 4; q++) {
                double su = (q & 1) == 0 ? 1.0 : -1.0, sv = (q & 2) == 0 ? 1.0 : -1.0;
                OFF[6 + q * 3 + k] = c + su * axes[6 + k] * halfW + sv * axes[3 + k] * halfH;
            }
            OFF[18 + k] = c + axes[6 + k] * halfW;
            OFF[21 + k] = c - axes[6 + k] * halfW;
            OFF[24 + k] = c + axes[3 + k] * halfH;
            OFF[27 + k] = c - axes[3 + k] * halfH;
        }
        if (!anyShape(level, ex, ey, ez)) return false;
        double tx = 0, ty = 0, tz = 0;
        // step B review 6: the pass with the smallest residual is kept (the residual of a pass = the longest way still needed by its worst point), so a tiny
        // slot, where a push brings another corner in, never ends on a worse or jumping answer
        double keepRes = INF, kx = 0, ky = 0, kz = 0;
        for (int it = 0; it <= MAX_ITER; it++) {
            double bestLen = 0, mx = 0, my = 0, mz = 0;
            for (int k = 0; k < POINTS; k++) {
                double x = ex + tx + OFF[k * 3], y = ey + ty + OFF[k * 3 + 1], z = ez + tz + OFF[k * 3 + 2];
                double up = exitAlong(level, x, y, z, 1, 1);
                if (up == 0.0) continue; // this point is in the air
                double best = up;
                int dir = 2; // +y first: a tie goes up
                for (int d = 0; d < 6; d++) {
                    if (d == 2) continue;
                    double e = exitAlong(level, x, y, z, d >> 1, (d & 1) == 0 ? 1 : -1);
                    if (e < best) {
                        best = e;
                        dir = d;
                    }
                }
                if (best == INF) continue; // walled in on every side: nothing to do
                double len = best + MARGIN;
                if (len > bestLen) {
                    bestLen = len;
                    int ax = dir >> 1;
                    double s = (dir & 1) == 0 ? 1.0 : -1.0;
                    mx = ax == 0 ? s * len : 0;
                    my = ax == 1 ? s * len : 0;
                    mz = ax == 2 ? s * len : 0;
                }
            }
            if (bestLen < keepRes) {
                keepRes = bestLen;
                kx = tx;
                ky = ty;
                kz = tz;
            }
            if (bestLen == 0.0 || it == MAX_ITER) break;
            tx += mx;
            ty += my;
            tz += mz;
        }
        out[0] = kx;
        out[1] = ky;
        out[2] = kz;
        return kx != 0.0 || ky != 0.0 || kz != 0.0;
    }

    /** True when any block cell near the plane has a collision shape (the cheap pre-check; a push can move a corner by up to a block, so the pad covers it a little). */
    private static boolean anyShape(BlockGetter level, double ex, double ey, double ez) {
        double minX = ex, maxX = ex, minY = ey, maxY = ey, minZ = ez, maxZ = ez;
        for (int k = 0; k < POINTS; k++) {
            double x = ex + OFF[k * 3], y = ey + OFF[k * 3 + 1], z = ez + OFF[k * 3 + 2];
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
        }
        int x0 = Mth.floor(minX - 0.01), x1 = Mth.floor(maxX + 0.01), y0 = Mth.floor(minY - 0.01), y1 = Mth.floor(maxY + 0.01), z0 = Mth.floor(minZ - 0.01), z1 = Mth.floor(maxZ + 0.01);
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    BlockState s = level.getBlockState(POS.set(x, y, z));
                    if (!s.isAir() && !s.getVisualShape(level, POS, CollisionContext.empty()).isEmpty()) return true;
                }
            }
        }
        return false;
    }

    /**
     * How far the point must move along {@code axis} (0 x, 1 y, 2 z) in {@code sign} (+1 or -1) to leave every collision shape: 0 when it is in none,
     * {@link #INF} when it does not get out within {@link #SCAN_LIMIT}.
     */
    static double exitAlong(BlockGetter level, double x, double y, double z, int axis, int sign) {
        double moved = 0.0;
        for (int i = 0; i < 4; i++) {
            int bx = Mth.floor(x), by = Mth.floor(y), bz = Mth.floor(z);
            BlockState s = level.getBlockState(POS.set(bx, by, bz));
            if (s.isAir()) return moved;
            VoxelShape shape = s.getVisualShape(level, POS, CollisionContext.empty()); // the shape that is drawn (step B review 2), as RigEyeWall
            if (shape.isEmpty()) return moved;
            PROBE.start(x - bx, y - by, z - bz, axis, sign);
            shape.forAllBoxes(PROBE);
            if (!PROBE.hit) return moved;
            double origin = axis == 0 ? bx : axis == 1 ? by : bz;
            double cur = axis == 0 ? x : axis == 1 ? y : z;
            double target = origin + PROBE.exit + sign * OUT;
            moved += Math.abs(target - cur);
            if (moved > SCAN_LIMIT) return INF;
            if (axis == 0) x = target;
            else if (axis == 1) y = target;
            else z = target;
        }
        return INF;
    }

    /** The boxes of one block's shape that hold the point (strictly inside), and the furthest face to leave through along the probe's direction. */
    private static final class Probe implements Shapes.DoubleLineConsumer {
        double rx, ry, rz, exit;
        int axis, sign;
        boolean hit;

        void start(double rx, double ry, double rz, int axis, int sign) {
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
            this.axis = axis;
            this.sign = sign;
            this.hit = false;
            this.exit = 0.0;
        }

        @Override
        public void consume(double x0, double y0, double z0, double x1, double y1, double z1) {
            if (rx > x0 + EPS && rx < x1 - EPS && ry > y0 + EPS && ry < y1 - EPS && rz > z0 + EPS && rz < z1 - EPS) {
                double e = axis == 0 ? (sign > 0 ? x1 : x0) : axis == 1 ? (sign > 0 ? y1 : y0) : (sign > 0 ? z1 : z0);
                if (!hit || (sign > 0 ? e > exit : e < exit)) exit = e;
                hit = true;
            }
        }
    }

    /**
     * One axis of the displacement applied this frame from last frame's {@code prev} and this frame's wanted {@code target} (blocks): a push at once (the
     * near plane must not pass the surface), a smaller push or none eases out over {@link RigEyeWall#RELEASE_TICKS}. {@code dtTicks} since the last call.
     */
    public static double smooth(double prev, double target, double dtTicks) {
        boolean sameSide = prev * target > 0.0 || (target == 0.0 && prev != 0.0);
        if (!sameSide || Math.abs(target) >= Math.abs(prev)) return target;
        double step = dtTicks <= 0 ? 0 : RELEASE_SPAN * dtTicks / RigEyeWall.RELEASE_TICKS;
        double gap = Math.abs(prev) - Math.abs(target);
        return prev - Math.signum(prev) * Math.min(step, gap);
    }
}
