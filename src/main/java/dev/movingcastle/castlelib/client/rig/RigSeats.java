package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.keys.KeysConfig;
import dev.movingcastle.castlelib.mixin.client.rig.ModelPartAccessor;
import dev.movingcastle.castlelib.rig.RigJoints;
import dev.movingcastle.castlelib.rig.math.RigChain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Smooth joints part 6 (spec section 5 and 7): the per-frame seat values of a player's four limbs, written to the limb's
 * hinge array at {@link RigSeatMath#HINGE} (so {@code copyHinges} carries them to sleeve, pants and armour). Called from
 * {@link RigPose#afterSetupAnim} after the waist follow and ahead of the {@code firing} gate. Never in the own-view hand
 * pass. Limb positions are untouched. No allocation per frame. Client (render) thread only.
 */
public final class RigSeats {
    private static volatile String modeOverride;
    private static float[] dists = new float[64];
    private static final double[] RB = new double[9], F = new double[9], SOCKET = new double[9], PART = new double[9],
            SPLIT = new double[4];
    private static final float[] VALUES = new float[3];
    private static final RigWaistFollow WAIST = new RigWaistFollow();
    /** Counters for the cost record (tests): seat splits made, limbs that got a non-zero seat. */
    private static long splits, seated;

    private RigSeats() {
    }

    /** The {@code rig_seats} option: always (default), posed or off. A test override wins. */
    public static String mode() {
        String o = modeOverride;
        if (o != null) return o;
        return KeysConfig.SPEC.isLoaded() ? KeysConfig.RIG_SEATS.get() : "always";
    }

    /** Tests: force the option (null = the config). */
    public static void setModeOverride(String mode) {
        modeOverride = mode;
    }

    public static long splits() {
        return splits;
    }

    public static long seated() {
        return seated;
    }

    public static void clearCounters() {
        splits = seated = 0;
    }

    /**
     * Third person, after the pose and the waist follow: seat values for {@code entity}'s limbs of {@code m}.
     *
     * @param posed         a Castle Lib pose touched this model this frame (the {@code posed} option needs it)
     * @param waistFollowed the arms were moved with the waist ({@link RigPose#followWaist}): the socket then includes it
     */
    public static void apply(HumanoidModel<?> m, LivingEntity entity, boolean posed, boolean waistFollowed) {
        if (!(m instanceof PlayerModel<?> pm) || !(entity instanceof Player)) return;
        if (!RigSeatMath.active(mode(), posed)) return;
        RigJoints joints = RigJointsReloader.current();
        RigJoints.SeatPlayers range = joints.seatPlayers();
        if (range == null || joints.seats().isEmpty()) return;
        float weight = rangeWeight(entity, range);
        if (weight <= 0F) return;
        RigJoints.Seat shoulder = joints.seats().get("shoulder"), hip = joints.seats().get("hip");
        double[] bodySocket = bodyRotation(m);
        if (shoulder != null) {
            double[] arms = bodySocket;
            if (waistFollowed) {
                RigChain bodyChain = chainOf(m.body);
                float[] h = ((RigPart) (Object) m.body).castlelib$hinges();
                if (bodyChain != null && WAIST.farRotation(bodyChain, h, F)) {
                    mul(RB, F, SOCKET);
                    arms = SOCKET;
                }
            }
            limb(m.rightArm, shoulder, arms, weight, pm.rightSleeve);
            limb(m.leftArm, shoulder, arms, weight, pm.leftSleeve);
        }
        if (hip != null) {
            limb(m.rightLeg, hip, RB, weight, pm.rightPants);
            limb(m.leftLeg, hip, RB, weight, pm.leftPants);
        }
    }

    private static double[] bodyRotation(HumanoidModel<?> m) {
        RigWaistFollow.toMatrix(m.body.xRot, m.body.yRot, m.body.zRot, RB);
        return RB;
    }

    /** The seat of one limb: split {@code socket^-1 * part}, the values, and the write to the limb and its twin. */
    static boolean limb(ModelPart part, RigJoints.Seat cfg, double[] socket, float weight, ModelPart twin) {
        RigChain chain = chainOf(part);
        if (chain == null) return false;
        RigWaistFollow.toMatrix(part.xRot, part.yRot, part.zRot, PART);
        // Q = socket^T * part (rotations: the inverse is the transpose)
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                SOCKET_Q[r * 3 + c] = socket[r] * PART[c] + socket[3 + r] * PART[3 + c] + socket[6 + r] * PART[6 + c];
            }
        }
        splits++;
        RigMeshCounters.split();
        RigSeatMath.split(SOCKET_Q, SPLIT);
        RigSeatMath.values(cfg, chain.minX, chain.maxX, chain.minZ, chain.maxZ, SPLIT[0], SPLIT[1], SPLIT[2], SPLIT[3], weight,
                VALUES);
        return write(part, twin);
    }

    private static final double[] SOCKET_Q = new double[9];

    private static boolean write(ModelPart part, ModelPart twin) {
        boolean any = VALUES[0] != 0F || VALUES[1] != 0F || VALUES[2] != 0F;
        RigPart rp = (RigPart) (Object) part;
        float[] h = rp.castlelib$hinges();
        if (any || (h != null && h.length > RigSeatMath.FLOAT_AT && (h[RigSeatMath.FLOAT_AT] != 0F || h[RigSeatMath.FLOAT_AT + 1] != 0F
                || h[RigSeatMath.FLOAT_AT + 2] != 0F))) {
            rp.castlelib$setHinge(RigSeatMath.HINGE, VALUES[0], VALUES[1], VALUES[2]);
            if (twin != null) ((RigPart) (Object) twin).castlelib$setHinge(RigSeatMath.HINGE, VALUES[0], VALUES[1], VALUES[2]);
        }
        if (any) seated++;
        return any;
    }

    /** The seat values the last {@link #limb} computed (tests): radians {sx, sz, tw}. */
    static float[] lastValues() {
        return VALUES;
    }

    // ------------------------------------------------------------------------------------------------ the range

    private static float rangeWeight(LivingEntity entity, RigJoints.SeatPlayers range) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return 1F;
        var players = mc.level.players();
        int n = players.size();
        if (n > dists.length) dists = new float[Math.max(n, dists.length * 2)];
        var cam = mc.gameRenderer.getMainCamera().getPosition();
        int self = -1;
        for (int i = 0; i < n; i++) {
            Player p = players.get(i);
            double dx = p.getX() - cam.x, dy = p.getY() - cam.y, dz = p.getZ() - cam.z;
            dists[i] = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (p == entity) self = i;
        }
        if (self < 0) return 1F; // not in the level's list (a screen drawing a player): near enough
        return RigSeatRange.weight(dists, n, self, range);
    }

    // ------------------------------------------------------------------------------------------------ helpers

    static RigChain chainOf(ModelPart part) {
        for (ModelPart.Cube c : ((ModelPartAccessor) (Object) part).castlelib$cubes()) {
            if (c instanceof RigCube rc) return rc.chain();
        }
        return null;
    }

    /** c = a * b, row-major 3x3, c separate. */
    private static void mul(double[] a, double[] b, double[] c) {
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) {
                c[r * 3 + k] = a[r * 3] * b[k] + a[r * 3 + 1] * b[3 + k] + a[r * 3 + 2] * b[6 + k];
            }
        }
    }
}
