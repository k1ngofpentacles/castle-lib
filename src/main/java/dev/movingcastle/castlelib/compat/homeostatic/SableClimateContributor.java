package dev.movingcastle.castlelib.compat.homeostatic;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import homeostatic.common.castle.Climate;
import homeostatic.common.castle.ClimateContributor;
import homeostatic.common.castle.ClimateSample;
import homeostatic.common.castle.Contribution;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Sable ships in the climate (homeostatic q2b, design A): a cabin shelters, ship heaters warm, and the ship's speed is wind.
 * This is the only class that names {@code dev.ryanhcode.sable}; it is registered by {@link SableClimateRegistration} only
 * when both Homeostatic (the castle fork) and Sable are loaded.
 *
 * <p>Homeostatic cannot see ship blocks: Sable keeps them in a far-away plot region of the same level. For the nearest ship whose
 * world bounds (grown by {@value #EYE_GROW}) contain the player's eye, the feet are transformed into that ship's plot
 * coordinates and the fork's {@link Climate#climate(ServerLevel, BlockPos)} reads the plot blocks there: only ship blocks live in
 * the plot region, so {@code sheltered} describes the cabin and {@code rawRadiation} the ship's heaters. Shelter is OR-ed and
 * radiation added by the caller's {@link Contribution}. A tilted ship is approximated by its plot axes: the feet are moved with
 * the full pose, but the scan box and the sky columns are plot-aligned, not tilted with the ship.
 *
 * <p>Wind: when Sable says the player is carried by a ship (standing on it, or riding a vehicle that is in it), the ship's speed at
 * the player's point, in mph, is added to {@code windMph}. It is apparent wind, and Homeostatic applies wind chill only when the
 * player is exposed. The speed is the rigid-body point velocity, linear plus angular, so a ship spinning in place counts.
 *
 * <p>Called about 1.5 times a second per player on the server thread. With no ship near it returns after one spatial query; it
 * keeps scratch objects, so it allocates only the plot {@code BlockPos} and what Sable's query returns. Server thread only.
 */
final class SableClimateContributor implements ClimateContributor {
    /** The box round the player in which ships are looked for, blocks. */
    static final double NEAR = 12.0;
    /** A ship's world bounds are grown by this before they must contain the eye. */
    static final double EYE_GROW = 2.0;
    /** metres per second to miles per hour. */
    static final double MPS_TO_MPH = 2.237;

    // scratch, server thread only
    private final BoundingBox3d probe = new BoundingBox3d();
    private final Vector3d feetPlot = new Vector3d();
    private final Vector3d feetWorld = new Vector3d();
    private final Vector3d velocity = new Vector3d();

    @Override
    public void contribute(ServerLevel level, ServerPlayer player, Contribution out) {
        AABB body = player.getBoundingBox();
        probe.set(body.minX - NEAR, body.minY - NEAR, body.minZ - NEAR, body.maxX + NEAR, body.maxY + NEAR, body.maxZ + NEAR);
        Iterable<SubLevel> ships = Sable.HELPER.getAllIntersecting(level, probe);
        var it = ships.iterator();
        if (!it.hasNext()) {
            return;
        }
        double ex = player.getX();
        double ey = player.getEyeY();
        double ez = player.getZ();
        SubLevel cabin = null;
        double best = Double.MAX_VALUE;
        while (it.hasNext()) {
            SubLevel ship = it.next();
            BoundingBox3dc b = ship.boundingBox();
            if (ex < b.minX() - EYE_GROW || ex > b.maxX() + EYE_GROW || ey < b.minY() - EYE_GROW || ey > b.maxY() + EYE_GROW
                    || ez < b.minZ() - EYE_GROW || ez > b.maxZ() + EYE_GROW) {
                continue;
            }
            Vector3dc at = ship.logicalPose().position();
            double dx = at.x() - ex;
            double dy = at.y() - ey;
            double dz = at.z() - ez;
            double d = dx * dx + dy * dy + dz * dz;
            if (d < best) {
                best = d;
                cabin = ship;
            }
        }
        feetWorld.set(player.getX(), player.getY(), player.getZ());
        if (cabin != null) {
            Pose3dc pose = cabin.logicalPose();
            pose.transformPositionInverse(feetWorld, feetPlot);
            ClimateSample sample = Climate.climate(level, BlockPos.containing(feetPlot.x, feetPlot.y, feetPlot.z));
            out.shelter |= sample.sheltered();
            out.radiation += sample.rawRadiation();
        }
        SubLevel carried = Sable.HELPER.getTrackingOrVehicleSubLevel(player);
        if (carried != null) {
            carried.logicalPose().transformPositionInverse(feetWorld, feetPlot);
            Sable.HELPER.getVelocity(level, carried, feetPlot, velocity);
            out.windMph += velocity.length() * MPS_TO_MPH;
        }
    }
}
