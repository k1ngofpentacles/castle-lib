package dev.movingcastle.castlelib.rig.math;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Twist chain D: the motion spread (spec {@code docs/design/castle-lib-twist-chain.md} section 3), pure. The same function as
 * {@code tools/rig/chain.py expand}; the shared fixture {@code tools/rig/fixtures/chain/expand.json} holds the cases both agree on.
 * NOT called at run time in this step (step 2 wires it for poses written from code).
 *
 * <p>A motion of {@code joints.json "motions"} has members; each takes {@code share x amount} (pass 1) cut to the range it has
 * left after the pose's own rows; what was cut goes to the next member with range left (pass 2: the members after the cut one in
 * listed order, then those before it); what nobody can take is {@link Result#unreachable}. Members with {@code follows} repeat the
 * taken amount of their leader (times {@code sign}), so the feet stay while the stance turns. {@code lag} and {@code late} are
 * kept on the new rows, not run.
 */
public final class RigMotionExpand {
    private static final double EPS = 1e-9;

    private RigMotionExpand() {
    }

    /** One channel row; {@code side} is main, off, center, right or left. {@code lag} is 0 and {@code late} false when absent. */
    public record Row(String joint, String axis, String side, double deg, double lag, boolean late) {
        public Row(String joint, String axis, String side, double deg) {
            this(joint, axis, side, deg, 0.0, false);
        }
    }

    /** The whole row list (input rows with the motion folded in), what no member could take (signed), and the warnings. */
    public record Result(List<Row> rows, double unreachable, List<String> warnings) {
    }

    private record Member(String id, String joint, String axis, String side, Object share, JsonObject scaleBy, double sign,
                          double[] range, String follows, double lag, boolean late, String fn, double pivotPx, double legPx, String feet) {
    }

    private static double num(JsonObject o, String k, double dflt) {
        return o.has(k) ? o.get(k).getAsDouble() : dflt;
    }

    private static Member member(JsonObject m) {
        Object share = 0.0;
        if (m.has("share")) {
            share = m.get("share").getAsJsonPrimitive().isString() ? (Object) m.get("share").getAsString() : (Object) m.get("share").getAsDouble();
        }
        double[] range = null;
        if (m.has("range")) {
            JsonArray r = m.getAsJsonArray("range");
            range = new double[]{r.get(0).getAsDouble(), r.get(1).getAsDouble()};
        }
        return new Member(m.has("id") ? m.get("id").getAsString() : null, m.get("joint").getAsString(), m.get("axis").getAsString(),
                m.has("side") ? m.get("side").getAsString() : "motion", share, m.has("scale_by") ? m.getAsJsonObject("scale_by") : null,
                num(m, "sign", 1.0), range, m.has("follows") ? m.get("follows").getAsString() : null, num(m, "lag", 0.0),
                m.has("late") && m.get("late").getAsBoolean(), m.has("fn") ? m.get("fn").getAsString() : null, num(m, "pivot_px", 0.0),
                num(m, "leg_px", 1.0), m.has("feet") ? m.get("feet").getAsString() : null);
    }

    private static double[] axisRange(JsonObject table, Member m) {
        if (m.range != null) return m.range;
        for (var e : table.getAsJsonObject("joints").getAsJsonObject(m.joint).getAsJsonArray("axes")) {
            JsonObject ax = e.getAsJsonObject();
            if (ax.get("id").getAsString().equals(m.axis)) return new double[]{ax.get("min").getAsDouble(), ax.get("max").getAsDouble()};
        }
        throw new IllegalArgumentException(m.joint + "." + m.axis + " is not in the joint table");
    }

    private static String sideOf(Member m, String motionSide) {
        return "motion".equals(m.side) ? motionSide : m.side;
    }

    private static double current(List<double[]> unused, List<Row> rows, String joint, String axis, String side) {
        double s = 0;
        for (Row r : rows) {
            if (r.joint.equals(joint) && r.axis.equals(axis) && r.side.equals(side)) s += r.deg;
        }
        return s;
    }

    /** The amount interval a member can still take (value = sign x amount); a range the pose passed leaves the way out, and includes 0. */
    private static double[] interval(double lo, double hi, double cur, double sign) {
        double vlo = Math.min(lo - cur, 0.0), vhi = Math.max(hi - cur, 0.0);
        return sign > 0 ? new double[]{vlo, vhi} : new double[]{-vhi, -vlo};
    }

    /**
     * Spreads {@code amount} of {@code motion} over its members. {@code table} is the parsed {@code joints.json}; {@code side} is the
     * motion's side (main, off, center, right, left).
     */
    public static Result expand(JsonObject table, String motion, double amount, String side, List<Row> poseRows) {
        return expand(table, motion, amount, side, poseRows, "planted");
    }

    /**
     * As above with the pose's feet mode (user ruling 2026-12-03 "Pose decides"): {@code planted} (default) keeps the members marked
     * {@code feet: planted} (the legs absorb the stance turn: ANATOMY, the lane's call); {@code pivot} leaves them out, the feet swivel with the hips.
     */
    public static Result expand(JsonObject table, String motion, double amount, String side, List<Row> poseRows, String feet) {
        if (!"planted".equals(feet) && !"pivot".equals(feet)) throw new IllegalArgumentException("feet " + feet + ": planted or pivot");
        JsonArray arr = table.getAsJsonObject("motions").getAsJsonObject(motion).getAsJsonArray("members");
        List<Member> members = new ArrayList<>();
        for (var e : arr) members.add(member(e.getAsJsonObject()));
        List<Row> rows = new ArrayList<>(poseRows);
        List<String> warn = new ArrayList<>();
        int n = members.size();

        double[] shares = new double[n];
        double taken = 0;
        int restAt = -1;
        for (int i = 0; i < n; i++) {
            Member m = members.get(i);
            if (m.share instanceof String) {
                restAt = i;
                continue;
            }
            double s = (Double) m.share;
            if (m.scaleBy != null) {
                if (!"cos".equals(m.scaleBy.get("fn").getAsString())) throw new IllegalArgumentException("scale_by fn unknown");
                double v = current(null, rows, m.scaleBy.get("joint").getAsString(), m.scaleBy.get("axis").getAsString(), side);
                s *= Math.cos(Math.toRadians(v));
            }
            shares[i] = s;
            taken += s;
        }
        if (restAt >= 0) shares[restAt] = 1.0 - taken;

        List<Integer> leaders = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (members.get(i).follows == null) leaders.add(i);
        }
        double[][] room = new double[n][];
        for (int i : leaders) {
            Member m = members.get(i);
            double[] r = axisRange(table, m);
            double[] ab = interval(r[0], r[1], current(null, rows, m.joint, m.axis, sideOf(m, side)), m.sign);
            if (m.id != null) {
                for (int f = 0; f < n; f++) {
                    Member fm = members.get(f);
                    if (!m.id.equals(fm.follows) || fm.fn != null || left(fm, feet)) continue;   // a computed correction takes no room
                    double[] fr = axisRange(table, fm);
                    double[] fi = interval(fr[0], fr[1], current(null, rows, fm.joint, fm.axis, sideOf(fm, side)), fm.sign);
                    ab[0] = Math.max(ab[0], fi[0]);
                    ab[1] = Math.min(ab[1], fi[1]);
                }
            }
            room[i] = new double[]{Math.min(ab[0], 0.0), Math.max(ab[1], 0.0)};
        }
        double[] want = new double[n], take = new double[n];
        for (int i : leaders) {
            want[i] = shares[i] * amount;
            take[i] = Math.max(room[i][0], Math.min(room[i][1], want[i]));
        }
        int ln = leaders.size();
        double[] cuts = new double[ln];
        for (int k = 0; k < ln; k++) cuts[k] = want[leaders.get(k)] - take[leaders.get(k)];
        double unreachable = 0.0;
        for (int k = 0; k < ln; k++) {
            double cut = cuts[k];
            if (Math.abs(cut) < EPS) continue;
            for (int step = 1; step < ln; step++) {
                int j = leaders.get((k + step) % ln);
                double free = cut > 0 ? room[j][1] - take[j] : room[j][0] - take[j];
                double give = cut > 0 ? Math.min(cut, free) : Math.max(cut, free);
                if (Math.abs(give) > EPS) {
                    take[j] += give;
                    cut -= give;
                }
                if (Math.abs(cut) < EPS) {
                    cut = 0.0;
                    break;
                }
            }
            unreachable += cut;
        }
        if (Math.abs(unreachable) < 1e-7) unreachable = 0.0;

        for (int i : leaders) {
            Member m = members.get(i);
            add(rows, warn, motion, m, m.sign * take[i], sideOf(m, side));
            if (m.id == null) continue;
            for (int f = 0; f < n; f++) {
                Member fm = members.get(f);
                if (m.id.equals(fm.follows) && !left(fm, feet)) add(rows, warn, motion, fm, fm.sign * follow(fm, take[i]), sideOf(fm, side));
            }
        }
        return new Result(rows, unreachable, warn);
    }

    /**
     * What a follower repeats of its leader's taken amount (deg). Plain: the amount. {@code fn} (GEOMETRY, planted feet): the stance turns by
     * {@code a}, a hip pivot {@code pivot_px} off the body's axis moves pivot_px sin(a) fore-aft and pivot_px (1 - cos a) sideways, and the
     * leg's own hip angle atan(shift / leg_px) puts the sole back: pivot_z = flexion, pivot_x = abduction.
     */
    private static boolean left(Member fm, String feet) {
        return "pivot".equals(feet) && "planted".equals(fm.feet);
    }

    private static double follow(Member fm, double amount) {
        if (fm.fn == null) return amount;
        double a = Math.toRadians(amount);
        return switch (fm.fn) {
            case "pivot_z" -> Math.toDegrees(Math.atan(fm.pivotPx * Math.sin(a) / fm.legPx));
            case "pivot_x" -> Math.toDegrees(Math.atan(fm.pivotPx * (1.0 - Math.cos(a)) / fm.legPx));
            default -> throw new IllegalArgumentException("follower fn " + fm.fn + " unknown");
        };
    }

    private static void add(List<Row> rows, List<String> warn, String motion, Member m, double deg, String side) {
        if (Math.abs(deg) < EPS) return;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (r.joint.equals(m.joint) && r.axis.equals(m.axis) && r.side.equals(side)) {
                rows.set(i, new Row(r.joint, r.axis, r.side, r.deg + deg, r.lag, r.late));
                if (m.fn != null) return;   // a computed correction folds into the pose's own row without a warning
                warn.add(m.joint + "." + m.axis + "." + side + ": a raw row and the motion " + motion
                        + " on the same axis (the raw row stands, the motion adds " + deg + ")");
                return;
            }
        }
        rows.add(new Row(m.joint, m.axis, side, deg, m.lag, m.late));
    }
}
