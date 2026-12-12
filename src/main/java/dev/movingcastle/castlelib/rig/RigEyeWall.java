package dev.movingcastle.castlelib.rig;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * One-pass own body, part 3 item 1 (USER card 2026-12-11, "Pull the eye back near a block (Recommended)"): the face eye sits 4 px (0.234 block) ahead of the
 * head's axis, so near a wall the camera's near plane can pass through it and the eye sees into the block. Within {@link #MARGIN} (0.1 block) of a solid
 * block in front of the face eye, the eye pulls back along the look toward the head's axis, so the near plane ({@link #NEAR}) never passes the wall.
 *
 * <p>The test is the one vanilla's own third-person camera uses ({@code Camera.getMaxZoom}): rays, here from the head's axis forward along the look,
 * from the centre and from eight points on a box of half-size {@link #BOX} about it (the near plane's corners reach 0.07 block sideways), the block-visual
 * shape, no fluids. Pure of any client class: common code, testable on the server. A cheap pre-check (every block cell around the segment is air or has no
 * visual shape) skips the rays when nothing is near, which is nearly always.
 */
public final class RigEyeWall {
    /** The pull starts when a block is within this of the face eye, blocks (USER card 2026-12-11). */
    public static final double MARGIN = 0.1;
    /** The camera's near clip distance (vanilla's {@code GameRenderer} near plane), blocks. */
    public static final double NEAR = 0.05;
    /** Half-size of the box the rays cover about the axis, blocks (as vanilla's third-person camera: 0.1). */
    public static final double BOX = 0.1;
    /** PROVISIONAL(eye-pullback-release): ticks the eye takes to come forward again once the wall is gone (an eased release; the pull-in is immediate, for safety). */
    public static final double RELEASE_TICKS = 3.0;

    private RigEyeWall() {
    }

    /**
     * How far from the head's axis point {@code (ax, ay, az)} along the unit look {@code (dx, dy, dz)} the eye may sit: {@code maxLen} (the face eye's
     * distance from the axis) when no block is within {@link #MARGIN} of it, less as a wall closes in, 0 at the axis. {@code ctx}: the entity the rays are cast for.
     */
    public static double reach(BlockGetter level, Entity ctx, double ax, double ay, double az, double dx, double dy, double dz, double maxLen) {
        if (maxLen <= 0 || !anyBlock(level, ax, ay, az, dx, dy, dz, maxLen + MARGIN + BOX)) return maxLen;
        // a basis across the look
        double ux, uy, uz;
        if (Math.abs(dy) < 0.9) { // u = up x look
            ux = dz;
            uy = 0;
            uz = -dx;
        } else { // looking (nearly) straight up or down: u = right-ish x look
            ux = 0;
            uy = -dz;
            uz = dy;
        }
        double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
        ux /= ul;
        uy /= ul;
        uz /= ul;
        double vx = dy * uz - dz * uy, vy = dz * ux - dx * uz, vz = dx * uy - dy * ux; // v = look x u
        double len = maxLen + MARGIN;
        double best = maxLen;
        for (int i = 0; i < 9; i++) { // the centre (i 0), the four edge midpoints (1-4), the four corners (5-8)
            int su = 0, sv = 0;
            if (i >= 1 && i <= 4) {
                su = i == 1 ? 1 : i == 2 ? -1 : 0;
                sv = i == 3 ? 1 : i == 4 ? -1 : 0;
            } else if (i >= 5) {
                su = (i & 1) * 2 - 1;
                sv = ((i >> 1) & 1) * 2 - 1;
            }
            double ox = ax + (su * ux + sv * vx) * BOX, oy = ay + (su * uy + sv * vy) * BOX, oz = az + (su * uz + sv * vz) * BOX;
            Vec3 from = new Vec3(ox, oy, oz), to = new Vec3(ox + dx * len, oy + dy * len, oz + dz * len);
            HitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, ctx));
            if (hit.getType() == HitResult.Type.MISS) continue;
            double r = hit.getLocation().distanceTo(from) - MARGIN;
            if (r < best) best = r;
        }
        return Math.max(0, Math.min(maxLen, best));
    }

    /** True when any block cell touched by the segment's box has a visual shape. Allocation free. */
    private static boolean anyBlock(BlockGetter level, double ax, double ay, double az, double dx, double dy, double dz, double len) {
        double ex = ax + dx * len, ey = ay + dy * len, ez = az + dz * len;
        double pad = BOX + 0.01;
        int x0 = (int) Math.floor(Math.min(ax, ex) - pad), x1 = (int) Math.floor(Math.max(ax, ex) + pad);
        int y0 = (int) Math.floor(Math.min(ay, ey) - pad), y1 = (int) Math.floor(Math.max(ay, ey) + pad);
        int z0 = (int) Math.floor(Math.min(az, ez) - pad), z1 = (int) Math.floor(Math.max(az, ez) + pad);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    BlockState s = level.getBlockState(pos.set(x, y, z));
                    if (!s.isAir() && !s.getVisualShape(level, pos, CollisionContext.empty()).isEmpty()) return true;
                }
            }
        }
        return false;
    }

    /**
     * The pull applied this frame from last frame's {@code prev} and this frame's wanted {@code target}, both in blocks of pull-back ({@code maxLen - reach}):
     * a wall closing in pulls at once (the near plane must not pass it), the release comes forward over {@link #RELEASE_TICKS}. {@code dtTicks} since the
     * last call (0 or less: unchanged release).
     */
    public static double smooth(double prev, double target, double dtTicks, double maxLen) {
        if (target >= prev) return target;
        double step = dtTicks <= 0 ? 0 : maxLen * dtTicks / RELEASE_TICKS;
        return Math.max(target, prev - step);
    }
}
