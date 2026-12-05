package dev.movingcastle.castlelib.rig;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

/**
 * PROVISIONAL(ground-probe) (lq-440g, USER decisions.md:934, :935): the ground probe for a carried pole (a trident held upright). Pure and common
 * side (no client classes), so the server GameTests call it. It reads the surface under the pole's butt and any block in front, and asks the arm for
 * a lift and a tilt ({@link Request}); how the arm answers is the look judge's ({@code CarryGroundAnswer}).
 *
 * <p>Body frame (model px, relative to the feet point, the player model's own px: 16 px = one model block, one model px = {@link #BLOCKS_PER_PX}
 * world blocks): x to the carrier's right, y up from the feet, z forward. The world is read through the body yaw (vanilla's {@code yBodyRot}:
 * forward {@code (-sin yaw, cos yaw)}). Flat ground returns exactly {@link Request#NONE}.
 */
public final class CarryGroundMath {
    /** World blocks per model px: {@code PlayerRenderer.scale} 0.9375 (a player is drawn at 15/16 of the model) over 16 px a block. */
    public static final double BLOCKS_PER_PX = 0.9375 / 16.0;
    /** The shaft is sampled for a block in its way every this many px. */
    public static final float SAMPLE_PX = 2F;
    private static final double EPS = 1e-6;
    /** A point counts as inside a collision box only when it is this far (blocks) within it, so a butt resting on a surface is not inside it. */
    private static final double INSIDE = 1e-4;

    private CarryGroundMath() {
    }

    /**
     * What the probe asks of the arm. {@code liftPx}: signed, model px along the body's up axis; positive raises the butt (a step ahead), negative
     * lowers it (a ledge drop). {@code tiltDeg}: signed, about the body's side axis, pivot at the grip; positive swings the butt toward the feet (the
     * shaft's top leans forward over it, the shaft leaving the block in front). Used when the shaft line, not only the butt, would cross a block.
     */
    public record Request(float liftPx, float tiltDeg) {
        public static final Request NONE = new Request(0F, 0F);

        public boolean isNone() {
            return liftPx == 0F && tiltDeg == 0F;
        }
    }

    /** The clamps and the easing time (joints.json {@code holds[..].ground}). */
    public record Limits(float liftMinPx, float liftMaxPx, float tiltMinDeg, float tiltMaxDeg, float tauS) {
    }

    /**
     * The request for a carrier at {@code feet} with body yaw {@code bodyYawDeg}, the pole's butt and grip points in the body frame (model px, not
     * leaned). Reference height is the feet (the block surface the carrier stands on). Lift: the top of the highest collision surface in the butt's
     * column, between {@code butt y + lift max} and {@code butt y + lift min}, minus the feet's height; none in range: the clamp's minimum. When the
     * lift needed exceeds the maximum, or the shaft (grip to butt, sampled every {@link #SAMPLE_PX}) crosses a collision box, the butt is swung about
     * the grip in 1 degree steps (at most {@code tilt max + 1} evaluations) until both hold.
     */
    public static Request target(BlockGetter level, double feetX, double feetY, double feetZ, float bodyYawDeg, Vector3f buttBodyPx, Vector3f gripBodyPx,
                                 Limits lim) {
        if (lim == null) return Request.NONE;
        double yaw = Math.toRadians(bodyYawDeg);
        double sin = Math.sin(yaw), cos = Math.cos(yaw);
        Frame fr = new Frame(feetX, feetY, feetZ, -cos, -sin, -sin, cos);
        int maxTilt = Math.max(0, (int) Math.floor(lim.tiltMaxDeg()));
        double liftMax = lim.liftMaxPx() * BLOCKS_PER_PX;
        float lift = 0F;
        int tilt = 0;
        for (int t = 0; t <= maxTilt; t++) {
            double rad = Math.toRadians(t);
            double c = Math.cos(rad), s = Math.sin(rad);
            double dy = buttBodyPx.y - gripBodyPx.y, dz = buttBodyPx.z - gripBodyPx.z;
            double bx = buttBodyPx.x, by = gripBodyPx.y + dy * c - dz * s, bz = gripBodyPx.z + dz * c + dy * s;
            if (t == 0) { // exact, not c = cos(0) rounded: the flat pose is the pole as authored
                by = buttBodyPx.y;
                bz = buttBodyPx.z;
            }
            double needed = needed(level, fr, bx, by, bz, lim);
            float l = clamp((float) (needed / BLOCKS_PER_PX), lim.liftMinPx(), lim.liftMaxPx());
            lift = l;
            tilt = t;
            boolean reach = needed <= liftMax + EPS;
            if (reach && !crosses(level, fr, gripBodyPx.x, gripBodyPx.y, gripBodyPx.z, bx, by, bz, l)) break;
        }
        float lf = clamp(lift, lim.liftMinPx(), lim.liftMaxPx());
        float tl = clamp(tilt, lim.tiltMinDeg(), lim.tiltMaxDeg());
        lf = lf + 0F; // -0 to +0
        tl = tl + 0F;
        return lf == 0F && tl == 0F ? Request.NONE : new Request(lf, tl);
    }

    /** One step of the easing, {@code ticks} elapsed ticks at once: {@code cur = target + (cur - target) exp(-dt / tau)}, dt 0.05 s a tick, snapping within 1e-3. */
    public static Request ease(Request cur, Request target, int ticks, float tauS) {
        if (tauS <= 0F) return target;
        if (ticks <= 0) return cur;
        float k = (float) Math.exp(-0.05 * ticks / tauS);
        float l = step(cur.liftPx(), target.liftPx(), k), t = step(cur.tiltDeg(), target.tiltDeg(), k);
        return l == 0F && t == 0F ? Request.NONE : new Request(l, t);
    }

    private static float step(float cur, float target, float k) {
        float v = target + (cur - target) * k;
        return Math.abs(v - target) < 1e-3F ? target + 0F : v + 0F;
    }

    /** {@code lerp(prev, cur, t)}; exactly {@link Request#NONE} when both are. */
    public static Request lerp(Request prev, Request cur, float t) {
        if (prev.isNone() && cur.isNone()) return Request.NONE;
        return new Request(prev.liftPx() + (cur.liftPx() - prev.liftPx()) * t + 0F, prev.tiltDeg() + (cur.tiltDeg() - prev.tiltDeg()) * t + 0F);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Body frame to world: feet, then the right and forward unit vectors' (x, z) parts. */
    private record Frame(double fx, double fy, double fz, double rx, double rz, double ux, double uz) {
        // rx, rz: right (x, z); ux, uz: forward (x, z)
        double x(double bx, double bz) {
            return fx + (bx * rx + bz * ux) * BLOCKS_PER_PX;
        }

        double y(double by) {
            return fy + by * BLOCKS_PER_PX;
        }

        double z(double bx, double bz) {
            return fz + (bx * rz + bz * uz) * BLOCKS_PER_PX;
        }
    }

    /**
     * The lift (blocks, relative to the feet) the butt at body point (bx, by, bz) needs: the highest collision top, at that column's x and z, of a
     * shape starting below {@code butt y + lift max}, scanning down to a block below {@code butt y + lift min}. Negative infinity when none.
     */
    private static double needed(BlockGetter level, Frame fr, double bx, double by, double bz, Limits lim) {
        double wx = fr.x(bx, bz), wy = fr.y(by), wz = fr.z(bx, bz);
        double high = wy + lim.liftMaxPx() * BLOCKS_PER_PX, low = wy + lim.liftMinPx() * BLOCKS_PER_PX;
        int bxI = (int) Math.floor(wx), bzI = (int) Math.floor(wz);
        double lx = wx - bxI, lz = wz - bzI;
        double best = Double.NEGATIVE_INFINITY;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = (int) Math.floor(high); y >= (int) Math.floor(low) - 1; y--) {
            pos.set(bxI, y, bzI);
            BlockState st = level.getBlockState(pos);
            VoxelShape shape = st.getCollisionShape(level, pos);
            if (shape.isEmpty()) continue;
            for (AABB a : shape.toAabbs()) {
                if (lx < a.minX || lx > a.maxX || lz < a.minZ || lz > a.maxZ) continue;
                if (y + a.minY >= high) continue; // wholly above what the butt can reach: not under it
                double top = y + a.maxY;
                if (top > best) best = top;
            }
        }
        if (best == Double.NEGATIVE_INFINITY) return best;
        double d = best - fr.fy();
        return Math.abs(d) < 1e-7 ? 0.0 : d;
    }

    /** True when a sample on the grip-to-butt line, the pole raised by {@code liftPx}, is inside a collision box. */
    private static boolean crosses(BlockGetter level, Frame fr, double gx, double gy, double gz, double bx, double by, double bz, float liftPx) {
        double len = Math.sqrt((bx - gx) * (bx - gx) + (by - gy) * (by - gy) + (bz - gz) * (bz - gz));
        int n = Math.max(1, (int) Math.ceil(len / SAMPLE_PX));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i <= n; i++) {
            double t = (double) i / n;
            double px = gx + (bx - gx) * t, py = gy + (by - gy) * t + liftPx, pz = gz + (bz - gz) * t;
            double wx = fr.x(px, pz), wy = fr.y(py), wz = fr.z(px, pz);
            int ix = (int) Math.floor(wx), iy = (int) Math.floor(wy), iz = (int) Math.floor(wz);
            pos.set(ix, iy, iz);
            VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
            if (shape.isEmpty()) continue;
            double lx = wx - ix, ly = wy - iy, lz = wz - iz;
            for (AABB a : shape.toAabbs()) {
                if (lx > a.minX + INSIDE && lx < a.maxX - INSIDE && ly > a.minY + INSIDE && ly < a.maxY - INSIDE && lz > a.minZ + INSIDE && lz < a.maxZ - INSIDE) return true;
            }
        }
        return false;
    }
}
