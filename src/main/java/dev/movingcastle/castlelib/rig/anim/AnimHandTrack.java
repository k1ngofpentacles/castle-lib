package dev.movingcastle.castlelib.rig.anim;

import org.joml.Quaternionf;

import java.util.List;

/**
 * lq-214 P2: one side's {@code first_person.hand} track as flat arrays (no JSON at sample time; pure, loads on any side). A key is
 * {@code M = T(pos_px / 16) * Rz(z) * Ry(y) * Rx(x)} in view space (x right, y up, z toward the viewer). Between two keys the
 * position lerps and the rotation slerps, the segment shaped by the leaving key's ease (the same shapes as the cue,
 * {@link AnimCueMath#ease}); before the first and after the last key the track holds that key.
 */
public final class AnimHandTrack {
    /** One key as parsed: time, ease, position px, rotation degrees (x, y, z). */
    public record Key(double t, AnimClipDef.Ease ease, float px, float py, float pz, float rxDeg, float ryDeg, float rzDeg) {
    }

    private final int n;
    private final double[] t;
    private final AnimClipDef.Ease[] ease;
    private final float[] pos; // 3 per key, px
    private final float[] quat; // 4 per key, x y z w
    private final float[] rotDeg; // 3 per key, as written

    /** Keys must be sorted by time. */
    public AnimHandTrack(List<Key> keys) {
        n = keys.size();
        t = new double[n];
        ease = new AnimClipDef.Ease[n];
        pos = new float[3 * n];
        quat = new float[4 * n];
        rotDeg = new float[3 * n];
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < n; i++) {
            Key k = keys.get(i);
            t[i] = k.t();
            ease[i] = k.ease();
            pos[3 * i] = k.px();
            pos[3 * i + 1] = k.py();
            pos[3 * i + 2] = k.pz();
            rotDeg[3 * i] = k.rxDeg();
            rotDeg[3 * i + 1] = k.ryDeg();
            rotDeg[3 * i + 2] = k.rzDeg();
            q.rotationZYX((float) Math.toRadians(k.rzDeg()), (float) Math.toRadians(k.ryDeg()), (float) Math.toRadians(k.rxDeg()));
            quat[4 * i] = q.x;
            quat[4 * i + 1] = q.y;
            quat[4 * i + 2] = q.z;
            quat[4 * i + 3] = q.w;
        }
    }

    public int size() {
        return n;
    }

    public double time(int i) {
        return t[i];
    }

    public AnimClipDef.Ease ease(int i) {
        return ease[i];
    }

    /** Key {@code i}'s position component {@code c} (0 x, 1 y, 2 z), px. */
    public float pos(int i, int c) {
        return pos[3 * i + c];
    }

    /** Key {@code i}'s rotation component {@code c} (0 x, 1 y, 2 z), degrees as written. */
    public float rotDeg(int i, int c) {
        return rotDeg[3 * i + c];
    }

    /** Key {@code i}'s quaternion component {@code c} (0 x, 1 y, 2 z, 3 w). */
    public float quat(int i, int c) {
        return quat[4 * i + c];
    }

    /** The track at clip time {@code time}: {@code out[0..2]} the position in px, {@code out[3..6]} the quaternion x y z w. No allocation. */
    public void sample(double time, float[] out) {
        if (n == 1 || time <= t[0]) {
            copy(0, out);
            return;
        }
        for (int i = 0; i < n; i++) {
            if (time < t[i]) break;
            copy(i, out);
            if (i + 1 < n && time < t[i + 1]) {
                double f = AnimCueMath.ease(ease[i], (time - t[i]) / (t[i + 1] - t[i]));
                int a = i, b = i + 1;
                for (int c = 0; c < 3; c++) out[c] = (float) (pos[3 * a + c] + (pos[3 * b + c] - pos[3 * a + c]) * f);
                slerp(quat, 4 * a, quat, 4 * b, (float) f, out, 3);
                return;
            }
        }
    }

    private void copy(int i, float[] out) {
        out[0] = pos[3 * i];
        out[1] = pos[3 * i + 1];
        out[2] = pos[3 * i + 2];
        out[3] = quat[4 * i];
        out[4] = quat[4 * i + 1];
        out[5] = quat[4 * i + 2];
        out[6] = quat[4 * i + 3];
    }

    /** Shortest-arc slerp of the quaternions at {@code a[ao..ao+3]} and {@code b[bo..bo+3]} into {@code out[oo..oo+3]}; nlerp when nearly parallel. */
    static void slerp(float[] a, int ao, float[] b, int bo, float f, float[] out, int oo) {
        float ax = a[ao], ay = a[ao + 1], az = a[ao + 2], aw = a[ao + 3];
        float bx = b[bo], by = b[bo + 1], bz = b[bo + 2], bw = b[bo + 3];
        float dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0) {
            bx = -bx;
            by = -by;
            bz = -bz;
            bw = -bw;
            dot = -dot;
        }
        float s0, s1;
        if (dot > 0.9995F) {
            s0 = 1 - f;
            s1 = f;
        } else {
            double th = Math.acos(Math.min(1.0, dot));
            double sin = Math.sin(th);
            s0 = (float) (Math.sin((1 - f) * th) / sin);
            s1 = (float) (Math.sin(f * th) / sin);
        }
        float x = s0 * ax + s1 * bx, y = s0 * ay + s1 * by, z = s0 * az + s1 * bz, w = s0 * aw + s1 * bw;
        float len = (float) Math.sqrt(x * x + y * y + z * z + w * w);
        out[oo] = x / len;
        out[oo + 1] = y / len;
        out[oo + 2] = z / len;
        out[oo + 3] = w / len;
    }
}
