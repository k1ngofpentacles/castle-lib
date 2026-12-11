package dev.movingcastle.castlelib.combat.posture;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import dev.movingcastle.castlelib.combat.strike.StrikeConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Movement at the click (combat slice 1c; design docs/design/combat-slice-sword-mace.md 3.5, decisions.md:1056-1058). The client sends
 * the movement input with the attack ({@link StrikeMoveRequest}: forward, back, left, right, sprint); the server checks every direction
 * against the player's own velocity and the sprint against its own flag, and reads the blow of the table from what counts. Pure maths
 * plus one claim per player who sent one (nothing for anyone else; a claim lives one tick).
 *
 * <p>Both halves use {@link #resolve}'s rule: the server with the validated velocity ({@link #validated}), the attacker's own client
 * with the claim as sent ({@link #claimed}) to predict the blow's length; a difference in length is what the server corrects.
 */
public final class StrikeMovement {
    private StrikeMovement() {
    }

    /** What the movement at the click is called: the row of the blow table it picks. */
    public enum Move { STANDING, FORWARD, LUNGE, BACK, LEFT, RIGHT }

    /** The five inputs at the click. */
    public record Claim(boolean forward, boolean back, boolean left, boolean right, boolean sprint) {
        public static final Claim NONE = new Claim(false, false, false, false, false);

        public int bits() {
            return (forward ? 1 : 0) | (back ? 2 : 0) | (left ? 4 : 0) | (right ? 8 : 0) | (sprint ? 16 : 0);
        }

        public static Claim ofBits(int b) {
            return new Claim((b & 1) != 0, (b & 2) != 0, (b & 4) != 0, (b & 8) != 0, (b & 16) != 0);
        }
    }

    /**
     * The blow row a claim picks, the claim taken as it is sent (the attacker's own client predicts from this): the first of forward
     * (lunge when the claim says sprint), back, left, right, else standing.
     */
    public static Move claimed(Claim c) {
        return claimed(c, 1.0, 1.0);
    }

    /**
     * As {@link #claimed(Claim)} with the size of the two inputs ({@code forwardSpeed} along the facing, {@code leftSpeed} sideways; only
     * their sizes count) for the diagonal rule: the attacker's own client passes its input impulses.
     */
    public static Move claimed(Claim c, double forwardSpeed, double leftSpeed) {
        return pick(c.forward(), c.back(), c.left(), c.right(), c.forward() && c.sprint(),
                Math.abs(forwardSpeed), Math.abs(leftSpeed), StrikeConfig.diagonalShare());
    }

    /**
     * The blow row the server reads: each claimed direction counts only when the velocity along it reaches {@code share} blocks a tick,
     * a lunge also needs {@code serverSprinting}, and left and right count only while {@code sideCuts}. {@code forwardSpeed} is the
     * horizontal velocity along the facing (negative: backward), {@code leftSpeed} along the player's left (negative: to the right).
     */
    public static Move validated(Claim c, double forwardSpeed, double leftSpeed, boolean serverSprinting, boolean sideCuts, double share) {
        return validated(c, forwardSpeed, leftSpeed, serverSprinting, sideCuts, share, StrikeConfig.DEFAULT_DIAGONAL_SHARE);
    }

    /** As above with the diagonal share ({@link StrikeConfig#diagonalShare()}). */
    public static Move validated(Claim c, double forwardSpeed, double leftSpeed, boolean serverSprinting, boolean sideCuts, double share,
                                 double diagonalShare) {
        boolean fwd = c.forward() && forwardSpeed >= share;
        boolean back = c.back() && -forwardSpeed >= share;
        boolean left = sideCuts && c.left() && leftSpeed >= share;
        boolean right = sideCuts && c.right() && -leftSpeed >= share;
        return pick(fwd, back, left, right, fwd && c.sprint() && serverSprinting, Math.abs(forwardSpeed), Math.abs(leftSpeed), diagonalShare);
    }

    /**
     * When a forward or back direction and a sideways one count at once (a diagonal), the larger velocity component wins, except that a
     * near-even diagonal goes to forward (decisions.md:1071, "within a share"): the forward/back component wins while it is at least
     * {@code diagonalShare} of the sideways one. (Forward and back, or left and right, cannot both count: one velocity.) The same
     * function reads the server's velocity and the client's input. PROVISIONAL(combat-slice): the share is {@link StrikeConfig#diagonalShare()}.
     */
    private static Move pick(boolean fwd, boolean back, boolean left, boolean right, boolean lunge,
                             double along, double across, double diagonalShare) {
        boolean side = left || right;
        if ((fwd || back) && side && along < diagonalShare * across) {
            return left ? Move.LEFT : Move.RIGHT; // clearly more sideways than forward
        }
        if (fwd) {
            return lunge ? Move.LUNGE : Move.FORWARD;
        }
        if (back) {
            return Move.BACK;
        }
        if (left) {
            return Move.LEFT;
        }
        return right ? Move.RIGHT : Move.STANDING;
    }

    // ------------------------------------------------------------------ the server's claims

    private record Stamped(Claim claim, long tick) {
    }

    private static final Map<UUID, Stamped> CLAIMS = new HashMap<>();

    /** The payload handler: keeps the claim of the attack that follows it (the client sends it just before the interact packet). */
    public static void handle(ServerPlayer player, Claim claim) {
        if (PostureTracker.dataOf(player.getMainHandItem()) == null) {
            return; // nobody without a posture weapon needs one
        }
        CLAIMS.put(player.getUUID(), new Stamped(claim, player.level().getGameTime()));
    }

    /** The claim sent for the click at {@code now} (same tick or the one before: the two packets may straddle a tick), taken once; none: no claim. */
    public static Claim take(ServerPlayer player, long now) {
        if (CLAIMS.isEmpty()) {
            return Claim.NONE;
        }
        Stamped s = CLAIMS.remove(player.getUUID());
        return s != null && now - s.tick() <= 1L && now - s.tick() >= 0L ? s.claim() : Claim.NONE;
    }

    /** The row the server reads for {@code claim} from the player's known velocity and sprint flag now (the config's share and side switch). */
    public static Move validate(ServerPlayer player, Claim claim) {
        if (claim == Claim.NONE || claim.bits() == 0) {
            return Move.STANDING;
        }
        Vec3 v = player.getKnownMovement();
        float yaw = player.getYRot() * Mth.DEG_TO_RAD;
        double sin = Mth.sin(yaw);
        double cos = Mth.cos(yaw);
        double forward = -sin * v.x + cos * v.z; // the facing is (-sin, cos); the left is (cos, sin)
        double left = cos * v.x + sin * v.z;
        return validated(claim, forward, left, player.isSprinting(), StrikeConfig.sideCuts(), StrikeConfig.movementShare(),
                StrikeConfig.diagonalShare());
    }

    /** Forgets every claim (server stop, tests, logout). */
    public static void reset() {
        CLAIMS.clear();
    }

    public static void forget(ServerPlayer player) {
        CLAIMS.remove(player.getUUID());
    }
}
