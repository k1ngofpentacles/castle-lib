package dev.movingcastle.castlelib.combat.dodge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * PROVISIONAL(dodge-roll-v1) (part 5b): the roll's travel table and the per-tick decision of the client driver ({@code RollDrive}), pure so a test needs no
 * client. The table is {@code assets/castlelib/rig/travel/dodge_roll.json} (written by tools/rig/gen_dodge_roll.py from the recording): per tick after the
 * press, blocks, {@code forward} along the dodge direction fixed at the press and {@code sideways} (+ to its right). Step {@code k} is the move into clip
 * tick {@code k}: the first driven tick is k = 1 (entry 0 is not used).
 */
public final class RollTravel {
    private RollTravel() {
    }

    /** The table: {@code forward} and {@code sideways} per tick, the clip tick where the recovery begins, and how many ticks each direction is driven. */
    public record Table(double[] forward, double[] sideways, double recoveryTick, int front, int left, int right, int back,
                        @javax.annotation.Nullable double[] armedSideways,
                        @javax.annotation.Nullable double[] backForward, @javax.annotation.Nullable double[] backSideways) {
        /** A table without an armed sideways array: an armed roll uses {@code sideways} then. */
        public Table(double[] forward, double[] sideways, double recoveryTick, int front, int left, int right, int back) {
            this(forward, sideways, recoveryTick, front, left, right, back, null, null, null);
        }

        public Table(double[] forward, double[] sideways, double recoveryTick, int front, int left, int right, int back, @javax.annotation.Nullable double[] armedSideways) {
            this(forward, sideways, recoveryTick, front, left, right, back, armedSideways, null, null);
        }

        /** The ticks driven for a direction code (0 front, 1 back, 2 left, 3 right: {@code AnimSignalMath}); never past the table (the backward dodge's own arrays when it has them). */
        public int ticksFor(int code) {
            int n = switch (code & 3) {
                case 1 -> back;
                case 2 -> left;
                case 3 -> right;
                default -> front;
            };
            return Math.min(n, ((code & 3) == 1 && backForward != null ? backForward.length : forward.length) - 1);
        }
    }

    /**
     * The backstep (the quick jump, DECIDED(backstep-quick-jump-basis)), its travel: as {@link #step(Table, int, double, double, double, boolean, int, double[])} for the dodge of direction code {@code code}: the backward dodge (code 1)
     * reads the table's own {@code back_forward_per_tick} / {@code back_sideways_per_tick} when it has them (the backstep: straight back along ({@code dx}, {@code dz}), sideways zero),
     * every other direction the shared arrays.
     */
    public static void step(Table t, int code, int k, double dx, double dz, double scale, boolean armed, int sideSign, double[] out) {
        if ((code & 3) == 1 && t.backForward != null && t.backSideways != null) {
            if (k < 0 || k >= t.backForward.length) {
                out[0] = 0;
                out[1] = 0;
                return;
            }
            double f = t.backForward[k] * scale, s = t.backSideways[k] * scale;
            out[0] = dx * f - dz * s;
            out[1] = dz * f + dx * s;
            return;
        }
        step(t, k, dx, dz, scale, armed, sideSign, out);
    }

    private static volatile boolean wallRecovery = true;

    /**
     * PROVISIONAL(roll-wall-stop): the wall rule's switch. {@code true} (the default): at a wall the push stops and the clip goes to its recovery;
     * {@code false}: the push stops and the roll plays on in place (the other reading, for the comparison film). {@code /castlelib anim rollwall}.
     */
    public static void wallRecovery(boolean recovery) {
        wallRecovery = recovery;
    }

    public static boolean wallRecovery() {
        return wallRecovery;
    }

    /** PROVISIONAL(roll-water-depth): the same test as {@code Dodge.waterRefuses}, on the depth above the feet alone. */
    public static boolean waterDeep(double fluidHeight) {
        return fluidHeight > Dodge.WATER_REFUSE_DEPTH;
    }

    /** What the driver does this tick. */
    public enum Verdict {
        /** Set the velocity to this tick's step. */
        DRIVE,
        /** On the ground no more: the table stops, the body keeps the velocity it had (vanilla's air physics take it); the clip plays on. */
        AIRBORNE,
        /** Against a wall: the push stops; the clip goes to its recovery (or plays on in place, the switch). */
        WALL
    }

    /**
     * The verdict for driven tick {@code k}. {@code onGround} and {@code horizontalCollision} are the player's flags as the last move left them. The
     * first driven tick ignores the collision flag: it predates the push (a player pressed against a wall who rolls away). Airborne first: a roll that has
     * left the ground does not snap to its recovery on a wall in the air.
     */
    public static Verdict verdict(int k, boolean onGround, boolean horizontalCollision) {
        if (!onGround) {
            return Verdict.AIRBORNE;
        }
        if (k >= 2 && horizontalCollision) {
            return Verdict.WALL;
        }
        return Verdict.DRIVE;
    }

    /**
     * PROVISIONAL(roll-wall-stop), never rewinds: as {@link #verdict(int, boolean, boolean)}, but a wall met at or after the clip's recovery marker
     * ({@code recoveryTick}, a clip tick, fractions allowed; driven tick {@code k} is clip tick {@code k}) is not a WALL: the get-up is playing and a
     * restart at the marker would rewind it. The push goes on (the wall blocks the body by itself) and the clip is left alone.
     */
    public static Verdict verdict(int k, boolean onGround, boolean horizontalCollision, double recoveryTick) {
        Verdict v = verdict(k, onGround, horizontalCollision);
        return v == Verdict.WALL && k >= recoveryTick ? Verdict.DRIVE : v;
    }

    /**
     * The roll's drive ends for the player (the client's {@code RollDrive} asks this every driven tick): water or swimming, death, a passenger, a spectator,
     * or {@code flinched} (PROVISIONAL(roll-ends-on-flinch): a hit's hitstun or stagger ended the roll). Sneaking is NOT an end condition any more (brief 3b:
     * sneak held at the end of the roll then takes effect as normal). Pure on the entity's state; tests call it on a server player.
     */
    public static boolean endsDrive(net.minecraft.world.entity.LivingEntity p, boolean flinched) {
        return flinched || p.isSpectator() || p.isPassenger() || !p.isAlive() || Dodge.waterRefuses(p);
    }

    /**
     * PROVISIONAL(dodge-roll-armed-v1.1): true when {@code clipPath} (a clip id's path, {@code combat/dodge/roll_front_armed_sword}, {@code roll_left_armed_mace}) is an armed roll, which
     * goes over the free shoulder: its sideways travel (relative to the dodge direction, as the bare roll's) is {@link Table#armedSideways}, not {@link Table#sideways}.
     */
    public static boolean isArmedClip(@javax.annotation.Nullable String clipPath) {
        return clipPath != null && clipPath.startsWith("combat/dodge/roll_") && clipPath.contains("_armed_");
    }

    /**
     * PROVISIONAL(dodge-roll-armed-left-hander): the binding row for a signal as {@link dev.movingcastle.castlelib.anim.BindingTable#resolve}, with one exception. An armed
     * roll clip is mirrored for a left-hander ({@code mirror_centre} negates its root yaw, which carries the side turn of roll_left_armed / roll_right_armed), so when
     * the row found for a left or right dodge (arg 2, 3) is an armed side clip and the player is left-handed, the row of the OTHER side is returned (its mirror turns
     * toward the dodge). No other row changes. Pure.
     */
    public static dev.movingcastle.castlelib.anim.BindingTable.Row resolveHanded(dev.movingcastle.castlelib.anim.BindingTable table, int signalIndex, int arg, int pose,
                                                                                int view, String kind, dev.movingcastle.castlelib.anim.BodyView body, boolean leftHanded) {
        return resolveHanded(table, signalIndex, arg, pose, view, kind, body, leftHanded, true);
    }

    /**
     * As above, with the slice-set rule of the guards: a binding row can only test the kind string, so when the row found is an armed roll clip and
     * {@code sliceSetPresent} is false (the kind is held but {@code SliceDraw.set(kind)} is null on this client) the signal is resolved again with no kind, which gives
     * the bare roll: the same answer as {@code RollArmed.armed}. Pure.
     */
    public static dev.movingcastle.castlelib.anim.BindingTable.Row resolveHanded(dev.movingcastle.castlelib.anim.BindingTable table, int signalIndex, int arg, int pose,
                                                                                int view, String kind, dev.movingcastle.castlelib.anim.BodyView body, boolean leftHanded,
                                                                                boolean sliceSetPresent) {
        dev.movingcastle.castlelib.anim.BindingTable.Row row = table.resolve(signalIndex, arg, pose, view, kind, body);
        if (row != null && !sliceSetPresent && isArmedClip(row.clip().getPath())) {
            row = table.resolve(signalIndex, arg, pose, view, null, body);
        }
        if (row == null || !leftHanded || (arg != 2 && arg != 3) || !isArmedClip(row.clip().getPath())) return row;
        dev.movingcastle.castlelib.anim.BindingTable.Row other = table.resolve(signalIndex, arg == 2 ? 3 : 2, pose, view, kind, body);
        return other == null ? row : other;
    }

    /**
     * The sideways sign of a roll's table: 1 for a bare roll and for an armed roll of a right-hander; -1 for an armed roll of a left-hander (the clip is mirrored for a
     * left-hander, {@code mirror_centre}, so the sideways travel is mirrored with it); 0 is never returned. {@code armed} is {@link #isArmedClip}.
     */
    public static int sideSign(boolean armed, boolean leftHanded) {
        return armed && leftHanded ? -1 : 1;
    }

    /**
     * As {@link #step(Table, int, double, double, double, double[])} for a roll of the armed kind or not: {@code armed} takes the table's armed sideways array (when it has
     * one, else the bare one) times {@code sideSign}.
     */
    public static void step(Table t, int k, double dx, double dz, double scale, boolean armed, int sideSign, double[] out) {
        if (k < 0 || k >= t.forward.length) {
            out[0] = 0;
            out[1] = 0;
            return;
        }
        double[] side = armed && t.armedSideways != null ? t.armedSideways : t.sideways;
        double f = t.forward[k] * scale, s = side[k] * scale * (armed ? sideSign : 1);
        out[0] = dx * f - dz * s;
        out[1] = dz * f + dx * s;
    }

    /**
     * The step of driven tick {@code k} along the horizontal unit direction ({@code dx}, {@code dz}) fixed at the press: forward along it, sideways to its
     * right ({@code (-dz, dx)}: for the facing {@code (-sin, cos)} the right is {@code (-cos, -sin)}), times {@code scale}. Writes {@code out[0]} (x) and
     * {@code out[1]} (z). A tick outside the table is a zero step.
     */
    public static void step(Table t, int k, double dx, double dz, double scale, double[] out) {
        if (k < 0 || k >= t.forward.length) {
            out[0] = 0;
            out[1] = 0;
            return;
        }
        double f = t.forward[k] * scale, s = t.sideways[k] * scale;
        out[0] = dx * f - dz * s;
        out[1] = dz * f + dx * s;
    }

    /** Parses the table file. Throws {@link IllegalArgumentException} on a bad one. */
    public static Table parse(JsonElement json) {
        JsonObject o = json.getAsJsonObject();
        double[] f = numbers(o.getAsJsonArray("forward_per_tick")), s = numbers(o.getAsJsonArray("sideways_per_tick"));
        if (f.length < 2 || f.length != s.length) {
            throw new IllegalArgumentException("travel: forward and sideways must be the same length, at least 2");
        }
        JsonObject t = o.getAsJsonObject("ticks");
        double[] armed = o.has("armed_sideways_per_tick") ? numbers(o.getAsJsonArray("armed_sideways_per_tick")) : null;
        if (armed != null && armed.length != f.length) {
            throw new IllegalArgumentException("travel: armed_sideways_per_tick must be as long as forward_per_tick");
        }
        double[] bf = o.has("back_forward_per_tick") ? numbers(o.getAsJsonArray("back_forward_per_tick")) : null;
        double[] bs = o.has("back_sideways_per_tick") ? numbers(o.getAsJsonArray("back_sideways_per_tick")) : null;
        if ((bf == null) != (bs == null) || (bf != null && (bf.length < 2 || bf.length != bs.length))) {
            throw new IllegalArgumentException("travel: back_forward_per_tick and back_sideways_per_tick must come together, the same length, at least 2");
        }
        return new Table(f, s, o.get("recovery_tick").getAsDouble(), t.get("front").getAsInt(), t.get("left").getAsInt(), t.get("right").getAsInt(),
                t.get("back").getAsInt(), armed, bf, bs);
    }

    private static double[] numbers(JsonArray a) {
        double[] out = new double[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsDouble();
            if (!Double.isFinite(out[i])) {
                throw new IllegalArgumentException("travel: entry " + i + " is not finite");
            }
        }
        return out;
    }
}
