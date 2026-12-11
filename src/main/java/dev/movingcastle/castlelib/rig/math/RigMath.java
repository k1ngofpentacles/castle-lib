/*
 * Adapted from Bendable Cuboids (MIT, Copyright (c) 2022 KosmX); changed by k1ngofpentacles: the hinge rotation of
 * BendUtil.applyBendToMatrix (translate to the hinge, rotateX, translate back) and BendableCuboid.applyBend's epsilon,
 * generalised to a chain of hinge planes at any y, a two-component bend (x and z) and a twist of the far side;
 * plane vertices take half of their hinge; matrices composed in plain floats with no allocation; no Minecraft classes.
 * Licence: licenses/bendable-cuboids.txt.
 */
package dev.movingcastle.castlelib.rig.math;

/**
 * Pure hinge maths for the joint rig (T0). JOML and java.* only.
 *
 * <p>Parameters are a {@code float[]} of three values per hinge, root out: {@code bendX, bendZ, twist} (radians; the
 * joints.json channels). Hinge {@code i} applied to a point: first {@code twist} about the long (Y) axis through the part
 * centre, then the bend (a SEAM hinge, the wrist, does it the other way round: the bend first, then the twist; the hand
 * is its own rigid piece and pronation turns it after the wrist bends): one rotation by sqrt(bendX^2 + bendZ^2) about the horizontal axis (bendX, 0, bendZ) through the
 * hinge point (bendX alone = a turn about the hinge's x axis, bendZ alone = about its z axis). Elbows and knees pass
 * bendZ 0 (card R4, the caller's rule); the mirror for the left side is the caller's too. A point in
 * segment {@code k} gets hinge {@code k-1} first, then {@code k-2}, ... down to hinge 0 (the far end in): for an arm's
 * hand, wrist bend, then the wrist twist (forearm pronation, written to the wrist triple: it turns only the hand piece), then the elbow bend.
 * The hand's frame is the same as when pronation sat on the elbow, since both twists turn about the same line.
 * A vertex on hinge plane {@code i} takes half of that hinge's bend and twist, then the full hinges below it.
 *
 * <p>Signs (fixed by the castlelib_rig_ tests): a negative bendX swings a far-low end (arm, leg) toward -Z, vanilla's
 * forward; a positive bendX swings a far-high end (waist) toward -Z. A positive bendZ swings a far-low end toward -X
 * (a far-high end toward +X).
 * Bend and twist below {@link #EPSILON} count as 0 (Bendable Cuboids' threshold); all zero returns an exact copy.
 */
public final class RigMath {
    /** Angles below this (radians) count as 0, as in Bendable Cuboids' applyBend. */
    public static final float EPSILON = 0.0001F;
    /** Distance (pixels) within which a vertex counts as on a hinge plane. */
    public static final float PLANE_EPSILON = 0.0001F;
    /** Work needed without zones (the arrays older callers allocate): segment, plane and temp slots. */
    private static final int PLAIN_WORK = 12 * (2 * RigChain.MAX_HINGES + 2);
    /** Size of the work array every caller may pass, with or without zones. */
    public static final int WORK_SIZE = PLAIN_WORK + zoneWork() + 24;

    /** How many hinges right after hinge {@code i} are bound to it (same height, same point: the hand's grip turn). */
    private static int boundAfter(RigChain chain, int i) {
        int c = 0;
        while (i + c + 1 < chain.hingeCount() && chain.bound(i + c + 1)) c++;
        return c;
    }
    /** Zone rings per hinge in the work array (RigMesh.Zones.MAX_STEPS + 1). */
    private static final int ZRINGS = RigMesh.Zones.MAX_STEPS + 1;

    private static int zoneWork() {
        // per hinge x ring: a 3x4 matrix (12) + cos and sin of the ring's twist (2); per hinge: 8 values
        return RigChain.MAX_HINGES * (RigMesh.Zones.MAX_STEPS + 1) * 14 + RigChain.MAX_HINGES * 8;
    }

    private static final ThreadLocal<float[]> WORK = ThreadLocal.withInitial(() -> new float[WORK_SIZE]);

    private RigMath() {
    }

    /** {@link #deform(float[], float[], int, RigChain, float[], float[])} with a per-thread work array. */
    public static void deform(float[] in, float[] out, int count, RigChain chain, float[] params) {
        deform(in, out, count, chain, params, WORK.get());
    }

    /**
     * Moves {@code count} xyz positions of the straight cube into the posed cube. {@code in} and {@code out} may be the
     * same array. {@code work} is at least {@link #WORK_SIZE} long; nothing is allocated.
     */
    public static void deform(float[] in, float[] out, int count, RigChain chain, float[] params, float[] work) {
        deform(in, out, count, chain, params, work, null);
    }

    /**
     * {@link #deform(float[], float[], int, RigChain, float[], float[])} for a mesh built with bend zones (spec section
     * 2): the vertices of a zone ring take the fan rule (outside corners turned by their share of the hinge, inside
     * corners on the crease point, the far end of the zone and everything past it as the far piece); every other vertex
     * is today's transform. {@code zones} null = today's deform exactly. Twist stays at the hinge plane (part 4 spreads it).
     */
    public static void deform(float[] in, float[] out, int count, RigChain chain, float[] params, float[] work,
                              RigMesh.Zones zones) {
        params = effective(chain, params);
        int n = chain.hingeCount();
        if (zones != null && zones.any() && !isStraight(n, params)) {
            deformZoned(in, out, count, chain, params, work, zones);
            return;
        }
        if (isStraight(n, params)) {
            if (in != out) System.arraycopy(in, 0, out, 0, count * 3);
            return;
        }
        // work slots of 12 (row-major 3x4 affine): 0..n = full matrix of segment k; MAX_HINGES+1+i = plane i; last = temp
        int planeBase = (RigChain.MAX_HINGES + 1) * 12;
        int temp = PLAIN_WORK - 12;
        identity(work, 0);
        for (int i = 0; i < n; i++) {
            float bx = angle(params[3 * i]);
            float bz = angle(params[3 * i + 1]);
            float twist = angle(params[3 * i + 2]);
            float hy = chain.hingeY(i);
            hinge(chain.centreX, hy, chain.centreZ, bx * 0.5F, bz * 0.5F, twist * 0.5F, chain.seam(i), work, temp);
            mul(work, i * 12, work, temp, work, planeBase + i * 12);
            hinge(chain.centreX, hy, chain.centreZ, bx, bz, twist, chain.seam(i), work, temp);
            mul(work, i * 12, work, temp, work, (i + 1) * 12);
        }
        for (int v = 0; v < count; v++) {
            int p = v * 3;
            float x = in[p], y = in[p + 1], z = in[p + 2];
            int slot = 0;
            for (int i = 0; i < n; i++) {
                float d = chain.past(i, y);
                if (d > PLANE_EPSILON) {
                    slot = (i + 1) * 12;
                } else {
                    if (d >= -PLANE_EPSILON) slot = planeBase + i * 12;
                    break;
                }
            }
            out[p] = work[slot] * x + work[slot + 1] * y + work[slot + 2] * z + work[slot + 3];
            out[p + 1] = work[slot + 4] * x + work[slot + 5] * y + work[slot + 6] * z + work[slot + 7];
            out[p + 2] = work[slot + 8] * x + work[slot + 9] * y + work[slot + 10] * z + work[slot + 11];
        }
    }

    /** Work layout of the zoned deform, after the plane's 14 slots: ring matrices, ring twists, per-hinge values. */
    private static final int ZM = 12 * (2 * RigChain.MAX_HINGES + 2);
    private static final int ZT = ZM + RigChain.MAX_HINGES * ZRINGS * 12;
    private static final int ZH = ZT + RigChain.MAX_HINGES * ZRINGS * 2;

    private static void deformZoned(float[] in, float[] out, int count, RigChain chain, float[] params, float[] work,
                                    RigMesh.Zones zones) {
        int n = chain.hingeCount();
        int temp = WORK_SIZE - 12;
        int temp2 = WORK_SIZE - 24;
        float cx = chain.centreX, cz = chain.centreZ;
        float sgnY = chain.farIsMaxY ? 1F : -1F;
        identity(work, 0);
        for (int i = 0; i < n; i++) {
            float bx = angle(params[3 * i]);
            float bz = angle(params[3 * i + 1]);
            float twist = angle(params[3 * i + 2]);
            float hy = chain.hingeY(i);
            // segment matrix past hinge i (the far frame, bit for bit today's)
            hinge(cx, hy, cz, bx, bz, twist, chain.seam(i), work, temp);
            mul(work, i * 12, work, temp, work, (i + 1) * 12);
            if (!zones.has(i)) {
                hinge(cx, hy, cz, bx * 0.5F, bz * 0.5F, twist * 0.5F, chain.seam(i), work, temp);
                mul(work, i * 12, work, temp, work, (RigChain.MAX_HINGES + 1 + i) * 12);
                continue;
            }
            int m = zones.steps[i];
            // hand-grip-axis: the hinges bound to this one (same point, no plane of their own) turn the far piece too, so the
            // zone's fan and its rings blend the whole far transform; the fan's direction takes their bend as an addition
            int bound = boundAfter(chain, i);
            float gx = 0F, gz = 0F;
            for (int b = 1; b <= bound; b++) {
                gx += angle(params[3 * (i + b)]);
                gz += angle(params[3 * (i + b) + 1]);
            }
            float fx = bx + gx, fz = bz + gz;
            float theta = (float) Math.sqrt(fx * fx + fz * fz);
            float ux = 1F, uz = 0F;
            if (theta > 0F) {
                ux = fx / theta;
                uz = fz / theta;
            }
            int h = ZH + i * 8;
            work[h] = sgnY * -uz;                  // n: the horizontal direction the far piece swings toward
            work[h + 1] = sgnY * ux;
            work[h + 2] = (float) Math.tan(Math.min(theta * 0.5F, (float) (Math.PI / 2.0) - 1.0E-6F));
            work[h + 3] = theta;
            work[h + 4] = ux;
            work[h + 5] = uz;
            // twist spread over a span (spec 2 step 5): the angle (0 = the hinge-plane rule above), and the bend-only far
            // matrix in the plane slot (a ring past the zone turns by the bend, then carries w * twist)
            work[h + 6] = zones.hasTwist(i) ? twist : 0F;
            if (work[h + 6] != 0F) {
                hinge(cx, hy, cz, bx, bz, 0F, false, work, temp);
                mul(work, i * 12, work, temp, work, (RigChain.MAX_HINGES + 1 + i) * 12);
            }
            float[] share = zones.shares[i];
            for (int j = 0; j < m; j++) {
                int ring = i * ZRINGS + j;
                float d = zones.ringPast(i, j);
                float w = d < -PLANE_EPSILON ? 0F : (d > PLANE_EPSILON ? 1F : 0.5F);
                boolean seamOrder = chain.seam(i); // a blended seam (the wrist) turns the far piece AFTER its bend: the ring's matrix carries the twist
                if (twist == 0F || w == 0F || seamOrder) {
                    work[ZT + ring * 2] = 1F;
                    work[ZT + ring * 2 + 1] = 0F;
                } else {
                    work[ZT + ring * 2] = (float) Math.cos(twist * w);
                    work[ZT + ring * 2 + 1] = (float) Math.sin(twist * w);
                }
                if (j > 0) { // ring 0 is the segment matrix before the hinge, ring m the one after it
                    hinge(cx, hy, cz, bx * share[j], bz * share[j], seamOrder ? twist * w : 0F, seamOrder, work, temp);
                    mul(work, i * 12, work, temp, work, ZM + ring * 12);
                    for (int b = 1; b <= bound; b++) { // the bound hinges' turns, by the same share, about the same point
                        hinge(cx, hy, cz, angle(params[3 * (i + b)]) * share[j], angle(params[3 * (i + b) + 1]) * share[j], 0F, false, work, temp);
                        mul(work, ZM + ring * 12, work, temp, work, temp2);
                        System.arraycopy(work, temp2, work, ZM + ring * 12, 12);
                    }
                }
            }
        }
        float lastD = Float.NaN, lastC = 1F, lastS = 0F; // the last ring's span twist (rings are 4 vertices in a row)
        int lastI = -1;
        for (int v = 0; v < count; v++) {
            int p = v * 3;
            float x = in[p], y = in[p + 1], z = in[p + 2];
            int slot = 0;
            int zi = -1, zj = 0;
            int tsi = -1; // hinge whose twist span holds this vertex outside its zone (rigid, twisted by w)
            float twd = 0F; // distance past that hinge's plane
            for (int i = 0; i < n; i++) {
                float d = chain.past(i, y);
                if (zones.has(i)) {
                    float far = zones.farPx[i], root = zones.rootPx[i];
                    boolean act = work[ZH + i * 8 + 6] != 0F;
                    if (d > far + PLANE_EPSILON) {
                        if (act && d < zones.twTo[i] - PLANE_EPSILON) {
                            slot = (RigChain.MAX_HINGES + 1 + i) * 12;
                            tsi = i;
                            twd = d;
                            break;
                        }
                        slot = (i + 1) * 12;
                        continue;
                    }
                    if (d < -root - PLANE_EPSILON) {
                        if (act && d > zones.twFrom[i] + PLANE_EPSILON) {
                            tsi = i;
                            twd = d;
                        }
                        break;
                    }
                    int m = zones.steps[i];
                    zj = Math.round((d + root) * m / (root + far));
                    zi = Math.max(0, Math.min(m, zj)) == m && !act ? -2 - i : i; // -2 - i: the zone's far ring
                    zj = Math.max(0, Math.min(m, zj));
                    twd = d;
                    break;
                }
                if (d > PLANE_EPSILON) {
                    slot = (i + 1) * 12;
                } else {
                    if (d >= -PLANE_EPSILON) slot = (RigChain.MAX_HINGES + 1 + i) * 12;
                    break;
                }
            }
            if (tsi >= 0) { // in a twist span, outside the zone: rigid piece, its corners twisted by w * twist first
                if (!(twd == lastD && tsi == lastI)) {
                    float a = work[ZH + tsi * 8 + 6] * zones.twistWeight(tsi, twd);
                    lastC = a == 0F ? 1F : (float) Math.cos(a);
                    lastS = a == 0F ? 0F : (float) Math.sin(a);
                    lastD = twd;
                    lastI = tsi;
                }
                float rx = x - cx, rz = z - cz;
                float qx = cx + lastC * rx + lastS * rz, qz = cz - lastS * rx + lastC * rz;
                out[p] = work[slot] * qx + work[slot + 1] * y + work[slot + 2] * qz + work[slot + 3];
                out[p + 1] = work[slot + 4] * qx + work[slot + 5] * y + work[slot + 6] * qz + work[slot + 7];
                out[p + 2] = work[slot + 8] * qx + work[slot + 9] * y + work[slot + 10] * qz + work[slot + 11];
                continue;
            }
            if (zi == -1) { // not in a zone: today's transform
                out[p] = work[slot] * x + work[slot + 1] * y + work[slot + 2] * z + work[slot + 3];
                out[p + 1] = work[slot + 4] * x + work[slot + 5] * y + work[slot + 6] * z + work[slot + 7];
                out[p + 2] = work[slot + 8] * x + work[slot + 9] * y + work[slot + 10] * z + work[slot + 11];
                continue;
            }
            if (zi < -1) { // the zone's far ring moves with the far piece
                slot = (-2 - zi + 1 + boundAfter(chain, -2 - zi)) * 12; // past the hinges bound to it too
                out[p] = work[slot] * x + work[slot + 1] * y + work[slot + 2] * z + work[slot + 3];
                out[p + 1] = work[slot + 4] * x + work[slot + 5] * y + work[slot + 6] * z + work[slot + 7];
                out[p + 2] = work[slot + 8] * x + work[slot + 9] * y + work[slot + 10] * z + work[slot + 11];
                continue;
            }
            int i = zi, j = zj, ring = i * ZRINGS + j;
            float ct = work[ZT + ring * 2], st = work[ZT + ring * 2 + 1];
            float spanTwist = work[ZH + i * 8 + 6];
            if (spanTwist != 0F) {
                if (!(twd == lastD && i == lastI)) {
                    float a = spanTwist * zones.twistWeight(i, twd);
                    lastC = a == 0F ? 1F : (float) Math.cos(a);
                    lastS = a == 0F ? 0F : (float) Math.sin(a);
                    lastD = twd;
                    lastI = i;
                }
                ct = lastC;
                st = lastS;
            }
            float rx = x - cx, rz = z - cz;
            float tx = ct * rx + st * rz, tz = -st * rx + ct * rz; // the twist at this ring, about the centre line
            int h = ZH + i * 8;
            float nx = work[h], nz = work[h + 1], theta = work[h + 3];
            float bulge = zones.bulge[i];
            if (bulge != 0F && theta > 0F) {
                float c = zones.shares[i][j];
                float f = 1F + bulge * (float) Math.sin(theta * 0.5F) * 4F * c * (1F - c);
                float across = tx * work[h + 4] + tz * work[h + 5];
                tx += (f - 1F) * across * work[h + 4];
                tz += (f - 1F) * across * work[h + 5];
            }
            float s = -(tx * nx + tz * nz); // positive outside the bend
            float yy = y;
            int mslot = i * 12;
            if (spanTwist != 0F && j == zones.steps[i]) { // the zone's far ring: the bend-only far frame
                mslot = (RigChain.MAX_HINGES + 1 + i) * 12;
            } else if (j > 0 && theta > 0F && s < -1.0E-6F) { // inside corner: on the crease point, clamped at the root end
                yy = chain.hingeY(i) - sgnY * Math.min(zones.rootPx[i], -s * work[h + 2]);
            } else if (j > 0) {
                mslot = ZM + ring * 12;
            }
            float qx = cx + tx, qz = cz + tz;
            out[p] = work[mslot] * qx + work[mslot + 1] * yy + work[mslot + 2] * qz + work[mslot + 3];
            out[p + 1] = work[mslot + 4] * qx + work[mslot + 5] * yy + work[mslot + 6] * qz + work[mslot + 7];
            out[p + 2] = work[mslot + 8] * qx + work[mslot + 9] * yy + work[mslot + 10] * qz + work[mslot + 11];
        }
    }

    /** {@link #farFrame(RigChain, int, float[], float[], float[])} with a per-thread work array. */
    public static void farFrame(RigChain chain, int segment, float[] params, float[] m16) {
        farFrame(chain, segment, params, m16, WORK.get());
    }

    /**
     * The 4x4 column-major matrix that carries a point fixed to {@code segment} (0 = root; {@code hingeCount()} = far end,
     * the hand on an arm) from straight to posed space: the same transform {@link #deform} gives that segment's vertices.
     */
    public static void farFrame(RigChain chain, int segment, float[] params, float[] m16, float[] work) {
        if (segment < 0 || segment > chain.hingeCount()) throw new IllegalArgumentException("segment " + segment);
        params = effective(chain, params);
        int temp = PLAIN_WORK - 12;
        identity(work, 0);
        for (int i = 0; i < segment; i++) {
            hinge(chain.centreX, chain.hingeY(i), chain.centreZ, angle(params[3 * i]), angle(params[3 * i + 1]),
                    angle(params[3 * i + 2]), chain.seam(i), work, temp);
            mul(work, 0, work, temp, work, 12);
            System.arraycopy(work, 12, work, 0, 12);
        }
        m16[0] = work[0];
        m16[1] = work[4];
        m16[2] = work[8];
        m16[3] = 0F;
        m16[4] = work[1];
        m16[5] = work[5];
        m16[6] = work[9];
        m16[7] = 0F;
        m16[8] = work[2];
        m16[9] = work[6];
        m16[10] = work[10];
        m16[11] = 0F;
        m16[12] = work[3];
        m16[13] = work[7];
        m16[14] = work[11];
        m16[15] = 1F;
    }

    /** True when every bend and twist of the chain is below {@link #EPSILON}: the straight cube, vanilla's path. */
    public static boolean isStraight(RigChain chain, float[] params) {
        return isStraight(chain.hingeCount(), effective(chain, params));
    }

    private static final ThreadLocal<float[]> SPREAD = ThreadLocal.withInitial(() -> new float[RigChain.MAX_HINGES * 3]);

    /**
     * Twist chain B: the per-hinge params of {@code chain}. A plain chain: {@code params} itself. A spread chain: its first
     * triple (the whole value) spread by the shares into a per-thread array (valid until the next call on this thread).
     * The result is never kept by the callers.
     */
    private static float[] effective(RigChain chain, float[] params) {
        if (!chain.spread()) return params;
        float[] e = SPREAD.get();
        chain.expand(params, e);
        return e;
    }

    private static boolean isStraight(int n, float[] params) {
        for (int i = 0; i < n; i++) {
            if (angle(params[3 * i]) != 0F || angle(params[3 * i + 1]) != 0F || angle(params[3 * i + 2]) != 0F)
                return false;
        }
        return true;
    }

    private static float angle(float a) {
        return Math.abs(a) < EPSILON ? 0F : a;
    }

    private static void identity(float[] m, int o) {
        for (int i = 0; i < 12; i++) m[o + i] = 0F;
        m[o] = 1F;
        m[o + 5] = 1F;
        m[o + 10] = 1F;
    }

    /**
     * Hinge affine through (hx, hy, hz): A = R(bendX, bendZ) * Ry(twist), or for a seam hinge A = Ry(twist) * R(bendX, bendZ)
     * (the one place that decides the order); translation h - A h. Row-major 3x4.
     * R is Rodrigues' formula: angle sqrt(bendX^2 + bendZ^2) about the unit axis (bendX, 0, bendZ) / angle; with bendZ 0 it
     * equals JOML rotateX(bendX), with bendX 0 rotateZ(bendZ).
     */
    private static void hinge(float hx, float hy, float hz, float bx, float bz, float twist, boolean seam, float[] o,
                              int off) {
        float bend = (float) Math.sqrt(bx * bx + bz * bz);
        float ux = 1F, uz = 0F;
        if (bend > 0F) {
            ux = bx / bend;
            uz = bz / bend;
        }
        float cb = (float) Math.cos(bend), sb = (float) Math.sin(bend);
        float k = 1F - cb;
        float r00 = cb + k * ux * ux, r01 = -sb * uz, r02 = k * ux * uz;
        float r10 = sb * uz, r11 = cb, r12 = -sb * ux;
        float r20 = k * ux * uz, r21 = sb * ux, r22 = cb + k * uz * uz;
        float ct = (float) Math.cos(twist), st = (float) Math.sin(twist);
        // Ry(t) as in JOML rotateY: x' = c x + s z, z' = -s x + c z
        float a00, a01, a02, a10, a11, a12, a20, a21, a22;
        if (seam) { // A = Ry(twist) * R(bend): the far piece bends, then turns about the long axis through the hinge point
            a00 = ct * r00 + st * r20;
            a01 = ct * r01 + st * r21;
            a02 = ct * r02 + st * r22;
            a10 = r10;
            a11 = r11;
            a12 = r12;
            a20 = -st * r00 + ct * r20;
            a21 = -st * r01 + ct * r21;
            a22 = -st * r02 + ct * r22;
        } else { // A = R(bend) * Ry(twist)
            a00 = r00 * ct - r02 * st;
            a01 = r01;
            a02 = r00 * st + r02 * ct;
            a10 = r10 * ct - r12 * st;
            a11 = r11;
            a12 = r10 * st + r12 * ct;
            a20 = r20 * ct - r22 * st;
            a21 = r21;
            a22 = r20 * st + r22 * ct;
        }
        o[off] = a00;
        o[off + 1] = a01;
        o[off + 2] = a02;
        o[off + 3] = hx - (a00 * hx + a01 * hy + a02 * hz);
        o[off + 4] = a10;
        o[off + 5] = a11;
        o[off + 6] = a12;
        o[off + 7] = hy - (a10 * hx + a11 * hy + a12 * hz);
        o[off + 8] = a20;
        o[off + 9] = a21;
        o[off + 10] = a22;
        o[off + 11] = hz - (a20 * hx + a21 * hy + a22 * hz);
    }

    /** c = a * b for row-major 3x4 affines; c must not overlap a or b. */
    private static void mul(float[] a, int ao, float[] b, int bo, float[] c, int co) {
        for (int r = 0; r < 3; r++) {
            float a0 = a[ao + r * 4], a1 = a[ao + r * 4 + 1], a2 = a[ao + r * 4 + 2], a3 = a[ao + r * 4 + 3];
            c[co + r * 4] = a0 * b[bo] + a1 * b[bo + 4] + a2 * b[bo + 8];
            c[co + r * 4 + 1] = a0 * b[bo + 1] + a1 * b[bo + 5] + a2 * b[bo + 9];
            c[co + r * 4 + 2] = a0 * b[bo + 2] + a1 * b[bo + 6] + a2 * b[bo + 10];
            c[co + r * 4 + 3] = a0 * b[bo + 3] + a1 * b[bo + 7] + a2 * b[bo + 11] + a3;
        }
    }
}
