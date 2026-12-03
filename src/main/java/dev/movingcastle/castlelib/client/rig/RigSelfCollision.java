package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.math.RigChain;
import dev.movingcastle.castlelib.rig.math.RigMath;
import dev.movingcastle.castlelib.rig.math.RigObb;
import dev.movingcastle.castlelib.rig.math.RigObbFit;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Rig lq-49: the held item and the forearms never pass through the head, the upper body or the other arm (user, q-71).
 * Pure (JOML and the pure rig classes only); one instance holds scratch, so one thread per instance (the render thread).
 *
 * <p>Clamp by blend-back (design rule R3: only what Castle Lib adds is changed): the four parts' states after
 * {@code setupAnim} ({@code vanilla}) and after the pose sources ({@code posed}) are blended
 * {@code vanilla + s (posed - vanilla)} per channel; {@link #solve} returns the largest {@code s} in [0, 1] (binary
 * search, {@link #STEPS} steps, resolution 1/64; the staged clamp {@link #solveStaged} searches the same grid from the top,
 * hinted by last frame's result, because the depth is not monotonic in the scale) for which no tested pair overlaps where it was clear at {@code s = 0}.
 * A pair that already overlaps in the vanilla pose (an arm hanging against an armoured body) may get deeper by at most
 * {@link #CONTACT_SLACK} before it counts (fix tight boxes: with none, a hair of extra depth from any pose returned 0).
 *
 * <p>Tested pairs, per arm A (other arm O): A's forearm and hand segments against the head and the upper body (the upper
 * arm meets the body at the shoulder and is not tested); A's held item against the head, the upper body and every
 * segment of O. The item is up to {@link RigObbFit#MAX_SEGMENTS} boxes (fix tight boxes) and every one is tested.
 * Everything in the model root frame, px (y down).
 *
 * <p>Growth (fix 2): every volume is grown by its armour and {@link #MARGIN}, except A's own forearm and hand against the
 * body, which are bare (vanilla draws the chestplate sleeve flush against the chest piece, so grown against grown
 * overlapped at the side seam whenever the hand rose), and the head against an item, grown by {@link #FACE_MARGIN}.
 *
 * <p>State layout ({@link #STATE} floats): per part ({@link #HEAD}, {@link #BODY}, {@link #RIGHT}, {@link #LEFT}),
 * {@link #PART} floats: x, y, z, xRot, yRot, zRot, then two hinges of (bendX, bendZ, twist) (radians, as RigPart).
 */
public final class RigSelfCollision {
    public static final int HEAD = 0, BODY = 1, RIGHT = 2, LEFT = 3;
    public static final int PART = 12;
    public static final int STATE = 4 * PART;
    /** Binary search steps (brief lq-49). */
    public static final int STEPS = 6;
    /** Margin added to every body volume (px); for an item against the head {@link #FACE_MARGIN} instead. */
    public static final float MARGIN = 0.25F;
    /** Fix 2 (lane call): the head's margin against a held item (px), so a blade or mace head never sits at the face. */
    public static final float FACE_MARGIN = 1.0F;
    /** A chainless arm is split where the elbow would be: 5 of 12 (card R2a). */
    private static final float ELBOW_FRACTION = 5F / 12F;
    /** Depth tolerance for a pair clear in the vanilla pose (px): any overlap past it counts. */
    private static final float EPS = 1.0E-3F;
    /** Extra depth a pair already overlapping in the vanilla pose may gain before it counts (px; fix tight boxes). */
    public static final float CONTACT_SLACK = 0.5F;
    private static final int CACHE = 16;
    private static final int MAX_PAIRS = 2 * (2 * 2 + RigObbFit.MAX_SEGMENTS * (2 + 3));
    /** Pair element names (debug): head, body, items, arm segments root out. */
    private static final String[] NAMES = {"head", "body", "item_r", "item_l", "arm_r", "forearm_r", "hand_r",
            "arm_l", "forearm_l", "hand_l"};
    private static final int N_HEAD = 0, N_BODY = 1, N_ITEM = 2, N_ARM = 4;

    /** What does not change with s: geometry, growth, items. Filled by the caller, reused. */
    public static final class Shape {
        /** Head box in the head part's frame (px): minX, minY, minZ, maxX, maxY, maxZ; null = no head volume. */
        public float[] headBox;
        /** The body's and the arms' boxes (un-grown, part frame, px), and their chains (null = rigid). */
        public final float[] bodyBox = new float[6], rightBox = new float[6], leftBox = new float[6];
        public RigChain bodyChain, rightChain, leftChain;
        public boolean hasBody, hasRight, hasLeft;
        /** Armour growth (px): head, body, arms; {@link #MARGIN} is added on top. */
        public float headGrow, bodyGrow, armGrow;
        /** PlayerModel.translateToHand's slim pivot shift (px): +0.5 right, -0.5 left; 0 when wide. */
        public float rightShift, leftShift;
        /**
         * The held items as boxes ({@link RigObb} layout) in the frame translateToHand + the hand frame leave on the pose
         * stack (block units): ItemInHandLayer's rotations, the display transform and the -0.5 centring already applied.
         * {@code 12 * k} floats (k boxes, fix tight boxes). Null = empty hand (no item test).
         */
        public float[] rightItem, leftItem;

        public void clear() {
            headBox = null;
            bodyChain = rightChain = leftChain = null;
            hasBody = hasRight = hasLeft = false;
            headGrow = bodyGrow = armGrow = 0F;
            rightShift = leftShift = 0F;
            rightItem = leftItem = null;
        }
    }

    // ---- scratch ----
    private final float[] state = new float[STATE];
    private final float[] part = new float[6];
    private final float[] hinge = new float[6];
    private final float[] m16 = new float[16];
    private final float[] work = new float[RigMath.WORK_SIZE];
    private final Matrix4f mat = new Matrix4f(), seg = new Matrix4f(), hand = new Matrix4f();
    private final Quaternionf q = new Quaternionf();
    private final RigWaistFollow follow = new RigWaistFollow();
    private final RigHandFrame handFrame = new RigHandFrame();
    private final float[] head = new float[RigObb.SIZE], faceHead = new float[RigObb.SIZE], body = new float[RigObb.SIZE];
    private final float[][] rightSeg = new float[3][RigObb.SIZE], leftSeg = new float[3][RigObb.SIZE];
    /** The arms' segments bare (no armour, no margin): own forearm and hand against the body (fix 2). */
    private final float[][] rightBare = new float[3][RigObb.SIZE], leftBare = new float[3][RigObb.SIZE];
    private int rightSegs, leftSegs;
    private final float[] item = new float[RigObb.SIZE];
    private final float[] base = new float[MAX_PAIRS], depth = new float[MAX_PAIRS];
    private final int[] pairs = new int[MAX_PAIRS];
    private int limit = -1;
    private boolean hasHead;

    // ---- cache: entity id -> (hash, s), 16 keys, LRU by a use counter ----
    private final int[] ids = new int[CACHE];
    private final int[] hashes = new int[CACHE];
    private final float[] scales = new float[CACHE];
    private final String[] limits = new String[CACHE];
    private final long[] used = new long[CACHE];
    private long clock;
    private int misses;

    public RigSelfCollision() {
        java.util.Arrays.fill(ids, Integer.MIN_VALUE);
    }

    /** {@link #solve}, cached by (entity id, hash): a repeated hash costs one scan of 16 ints. */
    public float solveCached(int entityId, int hash, Shape shape, float[] vanilla, float[] posed) {
        int free = 0;
        long oldest = Long.MAX_VALUE;
        for (int i = 0; i < CACHE; i++) {
            if (ids[i] == entityId) {
                used[i] = ++clock;
                if (hashes[i] == hash) return scales[i];
                free = i;
                oldest = Long.MIN_VALUE;
                break;
            }
            if (used[i] < oldest) {
                oldest = used[i];
                free = i;
            }
        }
        misses++;
        float s = solve(shape, vanilla, posed);
        ids[free] = entityId;
        hashes[free] = hash;
        scales[free] = s;
        limits[free] = limitingPair();
        used[free] = ++clock;
        return s;
    }

    /** The last scale stored for {@code entityId} (1 when none: never clamped or not posed). */
    public float last(int entityId) {
        for (int i = 0; i < CACHE; i++) if (ids[i] == entityId) return scales[i];
        return 1F;
    }

    /** The pair that limited the last stored scale of {@code entityId} ({@code "item_r/head"}); "" when s = 1 or none. */
    public String lastPair(int entityId) {
        for (int i = 0; i < CACHE; i++) if (ids[i] == entityId) return limits[i] == null ? "" : limits[i];
        return "";
    }

    /**
     * The pair that limited the last {@link #solve} (the first over its allowed depth at the smallest blend tried that
     * failed), as {@code "<a>/<b>"}; "" when that solve returned 1.
     */
    public String limitingPair() {
        if (limit < 0) return "";
        return NAMES[limit >> 4] + "/" + NAMES[limit & 15];
    }

    /** Cache misses so far (tests). */
    public int misses() {
        return misses;
    }

    public void clearCache() {
        java.util.Arrays.fill(ids, Integer.MIN_VALUE);
        java.util.Arrays.fill(used, 0L);
    }

    /** Hash of the two states and {@code extra} (items, armour, model identity). */
    public static int hash(float[] vanilla, float[] posed, int extra) {
        int h = extra;
        for (int i = 0; i < STATE; i++) h = 31 * h + Float.floatToIntBits(vanilla[i]);
        for (int i = 0; i < STATE; i++) h = 31 * h + Float.floatToIntBits(posed[i]);
        return h;
    }

    /** The largest blend s in [0, 1] with no new overlap (see the class note). 1 when nothing differs or nothing hits. */
    public float solve(Shape shape, float[] vanilla, float[] posed) {
        limit = -1;
        boolean differs = false;
        for (int i = 0; i < STATE && !differs; i++) differs = vanilla[i] != posed[i];
        if (!differs) return 1F;
        int n = depths(shape, vanilla, posed, 0F, base);
        if (n == 0) return 1F;
        int over = over(shape, vanilla, posed, 1F, n);
        if (over < 0) return 1F;
        limit = pairs[over];
        float lo = 0F, hi = 1F;
        for (int i = 0; i < STEPS; i++) {
            float mid = (lo + hi) * 0.5F;
            over = over(shape, vanilla, posed, mid, n);
            if (over < 0) {
                lo = mid;
            } else {
                hi = mid;
                limit = pairs[over];
            }
        }
        return lo;
    }

    // ---- lq-107: staged solve, the clamp gives up only the arm (elbow first, then shoulder), keeps the waist ----

    public static final int STAGE_POSED = 0, STAGE_HINGES = 1, STAGE_SHOULDER = 2, STAGE_WHOLE = 3;
    private final int[] stage = new int[2];
    private final float[] stageS = {1F, 1F};
    private float wholeS = 1F;
    private final boolean[] armHit = new boolean[2];
    /** Staged clamp: the scale grid (resolution of {@link #STEPS} bisection steps). */
    private static final int GRID = 1 << STEPS;
    /** Staged clamp: last frame's stage and grid step per arm for the entity being solved (-1 = none), set by the cache. */
    private final int[] hintStage = {-1, -1}, hintK = {-1, -1};

    private boolean clearAt(Shape sh, float[] vanilla, float[] posed, float[] out, int arm, int st, int k, int n) {
        composeArm(vanilla, posed, arm, st, (float) k / GRID, out);
        return !armOver(sh, out, arm, n);
    }

    /** The largest grid step k in [0, GRID) whose scale k / GRID leaves {@code arm} clear (0 when none above 0 is). */
    private int scanDown(Shape sh, float[] vanilla, float[] posed, float[] out, int arm, int st, int n, int hint) {
        int k;
        if (hint >= 1) {
            k = Math.min(GRID - 1, hint + 2);
            if (clearAt(sh, vanilla, posed, out, arm, st, k, n)) {
                while (k + 1 < GRID && clearAt(sh, vanilla, posed, out, arm, st, k + 1, n)) k++;
                return k;
            }
            k--;
        } else {
            k = GRID - 1;
        }
        for (; k > 0; k--) if (clearAt(sh, vanilla, posed, out, arm, st, k, n)) return k;
        return 0;
    }
    private int stage3Count;
    private final int[] cStage = new int[CACHE];
    private final float[] cRight = new float[CACHE], cLeft = new float[CACHE], cWhole = new float[CACHE];

    /** How many staged SOLVES (cache misses) fell back to the whole blend (stage 3) so far. */
    public int stage3Count() {
        return stage3Count;
    }

    private int stage3Frames;
    private boolean lastClamped;

    /**
     * True when the last {@link #solveStagedCached} changed anything (an arm staged, or the whole blend). The report scale
     * cannot say this: an arm at stage 2 scale 1 (hinges at vanilla, shoulder posed) reports 1 yet differs from the pose.
     */
    public boolean lastClamped() {
        return lastClamped;
    }

    /** lq-107 triage 2: how many {@link #solveStagedCached} calls (frames, hits included) used stage 3 so far (debug counter). */
    public int stage3Frames() {
        return stage3Frames;
    }

    /** 0 = right arm, 1 = left, from a pair's first element name. */
    private static int armOf(int name) {
        return name == N_ITEM || name == N_ARM || name == N_ARM + 1 || name == N_ARM + 2 ? 0 : 1;
    }

    /** Writes {@code arm}'s 12 channels into {@code out} for the stage and scalar (the rest of {@code out} untouched). */
    private static void composeArm(float[] vanilla, float[] posed, int arm, int st, float s, float[] out) {
        int o = (arm == 0 ? RIGHT : LEFT) * PART;
        for (int c = 0; c < PART; c++) {
            int i = o + c;
            boolean hinge = c >= 6;
            float v;
            if (st == STAGE_POSED) v = posed[i];
            else if (st == STAGE_HINGES) v = hinge ? vanilla[i] + s * (posed[i] - vanilla[i]) : posed[i];
            else v = hinge ? vanilla[i] : vanilla[i] + s * (posed[i] - vanilla[i]);
            out[i] = v;
        }
    }

    /** Rebuilds a staged result into {@code out}. */
    public static void compose(float[] vanilla, float[] posed, int stR, float sR, int stL, float sL, float whole, float[] out) {
        if (stR == STAGE_WHOLE || stL == STAGE_WHOLE) {
            blend(vanilla, posed, whole, out);
            return;
        }
        System.arraycopy(posed, 0, out, 0, STATE);
        if (stR != STAGE_POSED) composeArm(vanilla, posed, 0, stR, sR, out);
        if (stL != STAGE_POSED) composeArm(vanilla, posed, 1, stL, sL, out);
    }

    private boolean armOver(Shape sh, float[] arr, int arm, int n) {
        System.arraycopy(arr, 0, state, 0, STATE);
        depthsOfState(sh, depth);
        for (int i = 0; i < n; i++) {
            if (armOf(pairs[i] >> 4 & 15) == arm && depth[i] > allowed(base[i])) return true;
        }
        return false;
    }

    private boolean anyOver(Shape sh, float[] arr, int n) {
        System.arraycopy(arr, 0, state, 0, STATE);
        depthsOfState(sh, depth);
        for (int i = 0; i < n; i++) if (depth[i] > allowed(base[i])) return true;
        return false;
    }

    /**
     * The staged clamp (lq-107): fills {@code out} (head and body stay posed). Per arm with a pair over: stage 1 blends
     * its hinges, stage 2 (hinges at vanilla) its shoulder; if the arm at vanilla still hits, or any pair is still over
     * after both arms, stage 3 = {@link #solve}'s whole blend. Result in {@link #stageOf}, {@link #scaleOf}.
     */
    public void solveStaged(Shape sh, float[] vanilla, float[] posed, float[] out) {
        limit = -1;
        stage[0] = stage[1] = STAGE_POSED;
        stageS[0] = stageS[1] = 1F;
        wholeS = 1F;
        System.arraycopy(posed, 0, out, 0, STATE);
        boolean differs = false;
        for (int i = 0; i < STATE && !differs; i++) differs = vanilla[i] != posed[i];
        if (!differs) return;
        int n = depths(sh, vanilla, posed, 0F, base);
        if (n == 0) return;
        int first = over(sh, vanilla, posed, 1F, n);
        if (first < 0) return;
        limit = pairs[first];
        armHit[0] = armHit[1] = false;
        for (int i = 0; i < n; i++) {
            if (depth[i] > allowed(base[i])) armHit[armOf(pairs[i] >> 4 & 15)] = true;
        }
        boolean fallback = false;
        for (int a = 0; a < 2 && !fallback; a++) {
            if (!armHit[a]) continue;
            int st = STAGE_HINGES;
            composeArm(vanilla, posed, a, st, 0F, out);
            if (armOver(sh, out, a, n)) {
                st = STAGE_SHOULDER;
                composeArm(vanilla, posed, a, st, 0F, out);
                if (armOver(sh, out, a, n)) {
                    fallback = true;
                    break;
                }
            }
            // The arm can graze another part part-way and clear again (depth not monotonic in the scale: with the idle sway
            // forearm_r/body grazed at mid scales and a bisection collapsed a raised arm, watch item 2026-12-03). So the
            // largest clear scale on the 1/64 grid is searched from the top; with last frame's result for this arm and
            // stage as a hint (the sway changes the hash every frame) the search starts just above it: about 3 checks per
            // frame while a pose is held, a full scan (<= 63) only on the first frame.
            float lo = (float) scanDown(sh, vanilla, posed, out, a, st, n, hintStage[a] == st ? hintK[a] : -1) / GRID;
            if (st == STAGE_HINGES && lo <= 0F) {
                // lq-107 triage 3: hinges fully at vanilla with the shoulder posed is the stage 2 state at scale 1
                st = STAGE_SHOULDER;
                lo = 1F;
            }
            composeArm(vanilla, posed, a, st, lo, out);
            stage[a] = st;
            stageS[a] = lo;
        }
        if (!fallback && anyOver(sh, out, n)) fallback = true;
        if (fallback) {
            stage3Count++;
            wholeS = solve(sh, vanilla, posed);
            blend(vanilla, posed, wholeS, out);
            stage[0] = stage[1] = STAGE_WHOLE;
        }
    }

    /** Debug (tests): {depth, allowed} of the last limiting pair at the drawn state {@code drawn}; allocates. */
    public float[] debugLimitDepth(Shape sh, float[] drawn) {
        System.arraycopy(drawn, 0, state, 0, STATE);
        int n = depthsOfState(sh, depth);
        for (int i = 0; i < n; i++) if (pairs[i] == limit) return new float[]{depth[i], allowed(base[i]), base[i]};
        return new float[]{Float.NaN, Float.NaN, Float.NaN};
    }

    /** Debug (tests): every pair over its allowed depth at the drawn state, as text; allocates. */
    public String debugOver(Shape sh, float[] drawn) {
        System.arraycopy(drawn, 0, state, 0, STATE);
        int n = depthsOfState(sh, depth);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (depth[i] > allowed(base[i])) {
                b.append(NAMES[pairs[i] >> 4 & 15]).append('/').append(NAMES[pairs[i] & 15]).append(" d=").append(depth[i])
                        .append(" a=").append(allowed(base[i])).append(" b=").append(base[i]).append("; ");
            }
        }
        return b.toString();
    }

    public int stageOf(int arm) {
        return stage[arm];
    }

    public float scaleOf(int arm) {
        return stage[arm] == STAGE_WHOLE ? wholeS : stageS[arm];
    }

    private float reportScale() {
        if (stage[0] == STAGE_WHOLE) return wholeS;
        float s = 1F;
        for (int a = 0; a < 2; a++) if (stage[a] != STAGE_POSED) s = Math.min(s, stageS[a]);
        return s;
    }

    /** {@link #solveStaged}, cached by (entity id, hash); the cache keeps stage and scalar per arm. Returns the report scale. */
    public float solveStagedCached(int entityId, int hash, Shape sh, float[] vanilla, float[] posed, float[] out) {
        int free = 0;
        long oldest = Long.MAX_VALUE;
        for (int i = 0; i < CACHE; i++) {
            if (ids[i] == entityId) {
                used[i] = ++clock;
                if (hashes[i] == hash) {
                    compose(vanilla, posed, cStage[i] & 3, cRight[i], cStage[i] >> 2, cLeft[i], cWhole[i], out);
                    if ((cStage[i] & 3) == STAGE_WHOLE) stage3Frames++;
                    lastClamped = cStage[i] != 0;
                    return scales[i];
                }
                free = i;
                oldest = Long.MIN_VALUE;
                // watch item 2026-12-03: last frame's result is the search hint (the idle sway misses every frame)
                hintStage[0] = cStage[i] & 3;
                hintStage[1] = cStage[i] >> 2;
                hintK[0] = Math.round(cRight[i] * GRID);
                hintK[1] = Math.round(cLeft[i] * GRID);
                break;
            }
            if (used[i] < oldest) {
                oldest = used[i];
                free = i;
            }
        }
        misses++;
        solveStaged(sh, vanilla, posed, out);
        hintStage[0] = hintStage[1] = hintK[0] = hintK[1] = -1;
        ids[free] = entityId;
        hashes[free] = hash;
        scales[free] = reportScale();
        cStage[free] = stage[0] | stage[1] << 2;
        cRight[free] = stageS[0];
        cLeft[free] = stageS[1];
        cWhole[free] = wholeS;
        limits[free] = limitingPair();
        used[free] = ++clock;
        if (stage[0] == STAGE_WHOLE) stage3Frames++;
        lastClamped = cStage[free] != 0;
        return scales[free];
    }

    /** The stage of {@code entityId}'s last staged result: "" when posed, "whole", or e.g. {@code "R1 L2"} (1 hinges, 2 shoulder). */
    public String lastStage(int entityId) {
        for (int i = 0; i < CACHE; i++) {
            if (ids[i] != entityId) continue;
            int r = cStage[i] & 3, l = cStage[i] >> 2;
            if (r == STAGE_WHOLE) return "whole";
            if (r == 0 && l == 0) return "";
            return (r != 0 ? "R" + r : "") + (r != 0 && l != 0 ? " " : "") + (l != 0 ? "L" + l : "");
        }
        return "";
    }

    /**
     * Debug (fix 2): the held items' boxes in the model root frame (px, {@link RigObb} layout, 12 floats each) at blend
     * {@code s}, the waist follow applied, as {@code {right, left}}; an empty hand gives an empty array. Allocates.
     */
    public float[][] itemBoxes(Shape sh, float[] vanilla, float[] posed, float s) {
        depths(sh, vanilla, posed, s, depth);
        return itemBoxesOfState(sh);
    }

    /** {@link #itemBoxes} for an explicit drawn state (lq-107 triage 1: the staged result, not a whole blend). */
    public float[][] itemBoxesOfState(Shape sh, float[] drawn) {
        System.arraycopy(drawn, 0, state, 0, STATE);
        depthsOfState(sh, depth);
        return itemBoxesOfState(sh);
    }

    private float[][] itemBoxesOfState(Shape sh) {
        float[][] out = new float[2][];
        for (int side = 0; side < 2; side++) {
            int arm = side == 0 ? RIGHT : LEFT;
            float[] it = side == 0 ? sh.rightItem : sh.leftItem;
            boolean has = side == 0 ? sh.hasRight : sh.hasLeft;
            int boxes = it == null || !has ? 0 : Math.min(it.length / RigObb.SIZE, RigObbFit.MAX_SEGMENTS);
            out[side] = new float[boxes * RigObb.SIZE];
            for (int b = 0; b < boxes; b++) {
                itemBox(sh, arm, it, b * RigObb.SIZE);
                System.arraycopy(item, 0, out[side], b * RigObb.SIZE, RigObb.SIZE);
            }
        }
        return out;
    }

    /** Blends {@code vanilla} toward {@code posed} by {@code s} into {@code out}. */
    public static void blend(float[] vanilla, float[] posed, float s, float[] out) {
        for (int i = 0; i < STATE; i++) out[i] = vanilla[i] + s * (posed[i] - vanilla[i]);
    }

    /** The first pair over its allowed depth at blend s, or -1 when none is (see {@link #allowed}). */
    private int over(Shape shape, float[] vanilla, float[] posed, float s, int n) {
        depths(shape, vanilla, posed, s, depth);
        for (int i = 0; i < n; i++) {
            if (depth[i] > allowed(base[i])) return i;
        }
        return -1;
    }

    /**
     * The deepest a pair may go, given its depth at s = 0: in contact there (touching within {@code EPS}, or
     * overlapping), that depth plus {@link #CONTACT_SLACK}; clear there, the strict rule (any overlap past {@code EPS}).
     */
    public static float allowed(float vanillaDepth) {
        return vanillaDepth > -EPS ? Math.max(vanillaDepth, 0F) + CONTACT_SLACK : EPS;
    }

    /** Fills {@code out} with the depth of every tested pair at blend s; returns the pair count (same order each call). */
    private int depths(Shape sh, float[] vanilla, float[] posed, float s, float[] out) {
        blend(vanilla, posed, s, state);
        return depthsOfState(sh, out);
    }

    /** {@link #depths} for the state already in {@link #state}. */
    private int depthsOfState(Shape sh, float[] out) {
        // rig P3: head and arms ride the bent waist (as RigPose.followWaist)
        int b = BODY * PART;
        boolean bent = sh.bodyChain != null && follow.frame(sh.bodyChain, hingesOf(b), state[b], state[b + 1],
                state[b + 2], state[b + 3], state[b + 4], state[b + 5]);
        if (bent) {
            followPart(HEAD);
            followPart(RIGHT);
            followPart(LEFT);
        }
        hasHead = sh.headBox != null;
        if (hasHead) {
            float[] h = sh.headBox;
            RigObb.box(h[0], h[1], h[2], h[3], h[4], h[5], sh.headGrow + MARGIN, head);
            RigObb.box(h[0], h[1], h[2], h[3], h[4], h[5], sh.headGrow + FACE_MARGIN, faceHead);
            partMatrix(HEAD, 0F);
            mat.get(m16);
            RigObb.transform(m16, head, head);
            RigObb.transform(m16, faceHead, faceHead);
        }
        if (sh.hasBody) bodyUpper(sh);
        rightSegs = sh.hasRight ? segments(sh, RIGHT, sh.rightBox, sh.rightChain, sh.armGrow + MARGIN, rightSeg) : 0;
        leftSegs = sh.hasLeft ? segments(sh, LEFT, sh.leftBox, sh.leftChain, sh.armGrow + MARGIN, leftSeg) : 0;
        if (sh.hasBody) {
            if (sh.hasRight) segments(sh, RIGHT, sh.rightBox, sh.rightChain, 0F, rightBare);
            if (sh.hasLeft) segments(sh, LEFT, sh.leftBox, sh.leftChain, 0F, leftBare);
        }
        int n = 0;
        n = armPairs(sh, RIGHT, out, n);
        n = armPairs(sh, LEFT, out, n);
        return n;
    }

    private int armPairs(Shape sh, int arm, float[] out, int n) {
        boolean right = arm == RIGHT;
        float[][] own = right ? rightSeg : leftSeg, other = right ? leftSeg : rightSeg;
        float[][] bare = right ? rightBare : leftBare;
        int ownN = right ? rightSegs : leftSegs, otherN = right ? leftSegs : rightSegs;
        int ownName = N_ARM + (right ? 0 : 3), otherName = N_ARM + (right ? 3 : 0);
        for (int k = 1; k < ownN; k++) {
            int a = (ownName + Math.min(k, 2)) << 4;
            if (hasHead) n = put(out, n, RigObb.depth(own[k], head), a | N_HEAD);
            // fix 2: the arm's own segment bare against the grown body (the armour seam)
            if (sh.hasBody) n = put(out, n, RigObb.depth(bare[k], body), a | N_BODY);
        }
        float[] it = right ? sh.rightItem : sh.leftItem;
        if (it != null && ownN > 0) {
            int a = (N_ITEM + (right ? 0 : 1)) << 4;
            int boxes = Math.min(it.length / RigObb.SIZE, RigObbFit.MAX_SEGMENTS);
            for (int b = 0; b < boxes; b++) {
                itemBox(sh, arm, it, b * RigObb.SIZE);
                if (hasHead) n = put(out, n, RigObb.depth(item, faceHead), a | N_HEAD);
                if (sh.hasBody) n = put(out, n, RigObb.depth(item, body), a | N_BODY);
                for (int k = 0; k < otherN; k++) {
                    n = put(out, n, RigObb.depth(item, other[k]), a | (otherName + Math.min(k, 2)));
                }
            }
        }
        return n;
    }

    private int put(float[] out, int n, float d, int pair) {
        out[n] = d;
        pairs[n] = pair;
        return n + 1;
    }

    private void followPart(int p) {
        int o = p * PART;
        System.arraycopy(state, o, part, 0, 6);
        follow.apply(part);
        System.arraycopy(part, 0, state, o, 6);
    }

    private float[] hingesOf(int o) {
        System.arraycopy(state, o + 6, hinge, 0, 6);
        return hinge;
    }

    /** {@code mat} = T(pivot + shift x) Rz Ry Rx, as ModelPart.translateAndRotate (px). */
    private void partMatrix(int p, float shiftX) {
        int o = p * PART;
        mat.translation(state[o] + shiftX, state[o + 1], state[o + 2])
                .rotate(q.rotationZYX(state[o + 5], state[o + 4], state[o + 3]));
    }

    private void bodyUpper(Shape sh) {
        float[] bx = sh.bodyBox;
        RigChain c = sh.bodyChain;
        float cut = c != null ? c.hingeY(0) : (bx[1] + bx[4]) * 0.5F;
        // the upper half: y from the top of the box to the waist (y grows downward)
        RigObb.box(bx[0], bx[1], bx[2], bx[3], cut, bx[5], sh.bodyGrow + MARGIN, body);
        partMatrix(BODY, 0F);
        if (c != null) {
            RigMath.farFrame(c, 1, hingesOf(BODY * PART), m16, work);
            mat.mul(seg.set(m16));
        }
        mat.get(m16);
        RigObb.transform(m16, body, body);
    }

    /** The arm's segments (root out) as boxes in the root frame; returns the count. */
    private int segments(Shape sh, int arm, float[] bx, RigChain c, float grow, float[][] out) {
        int o = arm * PART;
        float[] h = hingesOf(o);
        int count = c != null ? c.hingeCount() + 1 : 2;
        for (int k = 0; k < count; k++) {
            float y0, y1;
            if (c != null) {
                y0 = k == 0 ? bx[1] : c.hingeY(k - 1);
                y1 = k == count - 1 ? bx[4] : c.hingeY(k);
            } else {
                float cut = bx[1] + (bx[4] - bx[1]) * ELBOW_FRACTION;
                y0 = k == 0 ? bx[1] : cut;
                y1 = k == 0 ? cut : bx[4];
            }
            RigObb.box(bx[0], y0, bx[2], bx[3], y1, bx[5], grow, out[k]);
            partMatrix(arm, 0F);
            if (c != null && k > 0) {
                RigMath.farFrame(c, k, h, m16, work);
                mat.mul(seg.set(m16));
            }
            mat.get(m16);
            RigObb.transform(m16, out[k], out[k]);
        }
        return count;
    }

    /**
     * The held item in the root frame (px): ItemInHandLayer.renderArmWithItem's order, translateToHand (pivot + slim
     * shift, ZYX angles, block units), then RigPose's hand frame, then the item's own box (already carrying the
     * layer's rotations and the display transform).
     */
    private void itemBox(Shape sh, int arm, float[] it, int off) {
        int o = arm * PART;
        float shift = arm == RIGHT ? sh.rightShift : sh.leftShift;
        RigChain c = arm == RIGHT ? sh.rightChain : sh.leftChain;
        mat.translation((state[o] + shift) / 16F, state[o + 1] / 16F, state[o + 2] / 16F)
                .rotate(q.rotationZYX(state[o + 5], state[o + 4], state[o + 3]));
        if (c != null && handFrame.compose(c, hingesOf(o), shift, state[o + 3], state[o + 4], state[o + 5], hand)) {
            mat.mul(hand);
        }
        mat.get(m16);
        System.arraycopy(it, off, item, 0, RigObb.SIZE);
        RigObb.transform(m16, item, item);
        RigObb.scale(item, 16F);
    }
}
