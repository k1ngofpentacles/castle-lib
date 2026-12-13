package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.rig.RigJoints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * Rig debug hooks (rig T2): tooling only, never gameplay, off by default. Two independent switches:
 * <ul>
 * <li>Pose overrides, {@link #set(String, String, String, float)}: anatomical degrees (px for {@code shift_y}) converted
 * through {@link RigJoints} (sign, left-side mirror) to channel values, applied at the end of {@code setupAnim} to the
 * LOCAL player only. Vanilla channels ({@code xRot}, {@code yRot}, {@code zRot}) replace the part's angle;
 * {@code shift_y} is added to the part's pivot y. Hinge channels ({@code bend_x}, {@code bend_z}, {@code twist}) are
 * stored ({@link RigHingeTable}), dumped, and since rig P1 drawn: written to the parts' {@link RigPart} hinges, which the
 * {@link RigCube}s of opted-in layers ({@link RigLayers}) draw; not drawn while the Bendable Cuboids mod is loaded.</li>
 * <li>The pose dump, {@link #dump(boolean, int)}: every {@code every}-th frame, one JSON line per humanoid whose model ran
 * {@code setupAnim} (players and mobs) into {@code <game dir>/logs/castlelib-rig-dump.jsonl} (appended; buffered,
 * flushed every second, closed when the dump is switched off or on logout). Format: {@code tools/rig/README.md}.</li>
 * </ul>
 * Idle cost: the render hook reads {@link #isActive()} (one volatile boolean) and returns. Since rig P2 both switches
 * run from {@link RigPose}'s hook after {@code setupAnim} in {@code LivingEntityRenderer.render} (final mob arms), after
 * the {@link RigPoseEvent}. The first-person hand pass is skipped unless {@link #firstPerson(boolean)} is on.
 * Client thread only.
 */
public final class RigDebug {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    /** Base parts in dump order; the names are the vanilla PlayerModel part names used by joints.json. */
    static final String[] PARTS = {"head", "body", "right_arm", "left_arm", "right_leg", "left_leg"};
    static final int HEAD = 0, BODY = 1, RIGHT_ARM = 2, LEFT_ARM = 3, RIGHT_LEG = 4, LEFT_LEG = 5;
    private static final int N = PARTS.length;
    private static final int MAX_HINGES = RigHingeTable.MAX_HINGES;
    private static final long FLUSH_NS = 1_000_000_000L;
    public static final String DUMP_FILE = "castlelib-rig-dump.jsonl";

    private static volatile boolean active;
    private static boolean overrides;
    private static volatile boolean firstPerson;
    private static final float[] rot = new float[N * 3];
    private static final boolean[] rotSet = new boolean[N * 3];
    private static final float[] shift = new float[N];
    private static final boolean[] shiftSet = new boolean[N];
    private static final float[] shiftZ = new float[N];
    private static final boolean[] shiftZSet = new boolean[N];
    private static final RigHingeTable HINGES = new RigHingeTable();
    private static final float[] HINGE_SCRATCH = new float[MAX_HINGES * 3];
    private static final boolean[] partSet = new boolean[N];

    private static boolean dumpOn;
    private static int dumpEvery = 1;
    private static long frame;
    private static boolean due;
    private static long startNs;
    private static long lastFlushNs;
    private static BufferedWriter writer;
    private static boolean writeFailed;
    private static final StringBuilder LINE = new StringBuilder(1024);

    private RigDebug() {
    }

    /** True while an override is set or the dump is on: the mixins' only check. */
    /** True while the pose dump is on (the base pass records its rows for the dump only then). */
    public static boolean dumping() {
        return dumpOn;
    }

    public static boolean isActive() {
        return active;
    }

    /**
     * Sets one override. {@code side}: {@code right}, {@code left}, {@code both}, or null / "" / {@code center} for a joint
     * without sides (neck, waist). Throws IllegalArgumentException on an unknown joint, axis or side.
     */
    public static void set(String jointId, String axisId, String side, float degrees) {
        if ("grip".equals(jointId)) { // the clip grip channel's rotation as a debug override (probe of the guard): axes x, y, z in degrees, Rz Ry Rx
            int i = "x".equals(axisId) ? 0 : "y".equals(axisId) ? 1 : "z".equals(axisId) ? 2 : -1;
            if (i < 0) throw new IllegalArgumentException("grip has axes x, y, z, not " + axisId);
            GRIP_DEG[i] = degrees;
            gripSet = true;
            overrides = true;
            active = true;
            return;
        }
        RigJoints joints = RigJointsReloader.current();
        RigJoints.Joint joint = joints.joint(jointId);
        if (joint == null) throw new IllegalArgumentException("unknown joint " + jointId + " (joints: " + joints.joints().keySet() + ")");
        RigJoints.Axis axis = joint.axis(axisId);
        if (axis == null) throw new IllegalArgumentException("joint " + jointId + " has no axis " + axisId);
        String s = side == null || side.isEmpty() ? RigJoints.CENTER : side;
        if ("both".equals(s)) {
            setOne(joints, joint, axis, RigJoints.RIGHT, degrees);
            setOne(joints, joint, axis, RigJoints.LEFT, degrees);
        } else {
            setOne(joints, joint, axis, s, degrees);
        }
        overrides = true;
        active = true;
    }

    private static void setOne(RigJoints joints, RigJoints.Joint joint, RigJoints.Axis axis, String side, float degrees) {
        List<String> parts = joint.parts().get(side);
        if (parts == null) throw new IllegalArgumentException("joint " + joint.id() + " has no side " + side + " (sides: " + joint.parts().keySet() + ")");
        int p = -1;
        for (String name : parts) {
            p = indexOf(name);
            if (p >= 0) break;
        }
        if (p < 0) throw new IllegalArgumentException("joint " + joint.id() + " side " + side + " moves no base part: " + parts);
        float v = axis.toChannel(side, degrees);
        RigJoints.Channel ch = axis.channel();
        switch (ch) {
            case X_ROT, Y_ROT, Z_ROT -> {
                int i = p * 3 + ch.ordinal();
                rot[i] = v;
                rotSet[i] = true;
            }
            case SHIFT_Y -> {
                shift[p] = v;
                shiftSet[p] = true;
            }
            case SHIFT_Z -> {
                shiftZ[p] = v;
                shiftZSet[p] = true;
            }
            case ROLL -> throw new IllegalArgumentException("axis " + axis.id() + " is a roll channel: set it through RigPoseEvent (no debug override yet)");
            default -> {
                HINGES.put(joints, p, joint.id(), ch, v);
            }
        }
        partSet[p] = true;
    }

    private static int indexOf(String part) {
        for (int i = 0; i < N; i++) {
            if (PARTS[i].equals(part)) return i;
        }
        return -1;
    }

    private static final float[] GRIP_DEG = new float[3];
    private static volatile boolean gripSet;

    /** The grip override's rotation (degrees about x, y, z of the hold's frame, applied Rz Ry Rx) into {@code out}; false when none is set. */
    public static boolean gripOverride(float[] out) {
        if (!gripSet) return false;
        System.arraycopy(GRIP_DEG, 0, out, 0, 3);
        return true;
    }

    /** Drops every override (the dump switch is left as it is). */
    public static void clear() {
        java.util.Arrays.fill(GRIP_DEG, 0F);
        gripSet = false;
        java.util.Arrays.fill(rot, 0F);
        java.util.Arrays.fill(rotSet, false);
        java.util.Arrays.fill(shift, 0F);
        java.util.Arrays.fill(shiftSet, false);
        java.util.Arrays.fill(shiftZ, 0F);
        java.util.Arrays.fill(shiftZSet, false);
        HINGES.clear();
        java.util.Arrays.fill(partSet, false);
        overrides = false;
        active = dumpOn;
    }

    /** Switches the dump on (every {@code every}-th frame, at least 1) or off (flushes and closes the file). */
    public static void dump(boolean on, int every) {
        dumpEvery = Math.max(1, every);
        if (on && !dumpOn) {
            frame = 0;
            due = true;
            startNs = System.nanoTime();
            lastFlushNs = startNs;
            writeFailed = false;
        }
        dumpOn = on;
        if (!on) closeDump();
        active = overrides || dumpOn;
    }

    /** Stored hinge channel value (radians), for tests and tools: part index, hinge index, slot (0 bend_x, 1 bend_z, 2 twist). */
    public static float hingeValue(String part, int hingeIndex, int slot) {
        int p = indexOf(part);
        return p < 0 ? 0F : HINGES.value(p, hingeIndex, slot);
    }

    /** Frame start (RenderFrameEvent.Pre): advances the dump frame counter and flushes once a second. */
    static void onFrame() {
        if (!dumpOn) return;
        frame++;
        RigMeshCounters.endFrame(); // smooth joints part 5/6: the last frame's counts, printed on this frame's lines
        due = frame % dumpEvery == 0;
        long now = System.nanoTime();
        if (writer != null && now - lastFlushNs >= FLUSH_NS) {
            lastFlushNs = now;
            try {
                writer.flush();
            } catch (IOException e) {
                fail(e);
            }
        }
    }

    static void closeDump() {
        if (writer == null) return;
        try {
            writer.close();
        } catch (IOException e) {
            LOGGER.warn("[castlelib] rig dump: close failed ({})", e.toString());
        }
        writer = null;
    }

    /**
     * Rig P2: the overrides also pose the local player's first-person hand pass (harness option {@code first_person}).
     * Off by default: debug overrides are third-person only.
     */
    public static void firstPerson(boolean on) {
        firstPerson = on;
    }

    /** True while overrides are set and {@link #firstPerson(boolean)} is on. */
    public static boolean firstPersonActive() {
        return firstPerson && overrides;
    }

    /** Rig lq-47: the arm angle overrides set, in {@link RigPose#firstPersonShoulder()}'s bit layout. */
    static int armRotMask() {
        int m = 0;
        for (int c = 0; c < 3; c++) {
            if (rotSet[RIGHT_ARM * 3 + c]) m |= 1 << c;
            if (rotSet[LEFT_ARM * 3 + c]) m |= 1 << (3 + c);
        }
        return m;
    }

    /** Rig review finding 1: true when an override poses a leg of {@code entity} (the local player only) this frame. */
    static boolean legsOverridden(LivingEntity entity) {
        return overrides && entity == Minecraft.getInstance().player && (partSet[RIGHT_LEG] || partSet[LEFT_LEG]);
    }

    /** Rig P2: the first-person hand pass ({@link RigPose}); true when the overrides were applied. */
    public static boolean onFirstPerson(HumanoidModel<?> model, LivingEntity entity) {
        if (!firstPersonActive() || entity != Minecraft.getInstance().player) return false;
        apply(model);
        return true;
    }

    /**
     * Called by {@link RigPose} after {@code setupAnim} in {@code LivingEntityRenderer.render} (rig P2: after the
     * subclass arms of zombies and skeletons, so the dump sees the final pose; the {@link RigPoseEvent} has fired before
     * this, so the overrides win) once {@link #isActive()} is true. {@code player} is true for a PlayerModel (the caller
     * re-copies the overlays after this returns true).
     *
     * @return true when overrides were applied to this model
     */
    public static boolean onRender(HumanoidModel<?> model, LivingEntity entity, boolean player, boolean slim) {
        boolean posed = false;
        if (overrides && entity == Minecraft.getInstance().player) {
            apply(model);
            posed = true;
        }
        return posed;
    }

    /**
     * Rig lq-49: the dump line for this entity, written after the self-collision clamp (so the angles are the drawn ones
     * and {@code collision_scale} is this frame's) and before the waist follow.
     */
    public static void afterPose(HumanoidModel<?> model, LivingEntity entity, boolean player, boolean slim) {
        if (dumpOn && due) write(model, entity, player, slim, overrides && entity == Minecraft.getInstance().player);
    }

    private static void apply(HumanoidModel<?> m) {
        for (int p = 0; p < N; p++) {
            if (!partSet[p]) continue;
            ModelPart part = part(m, p);
            int i = p * 3;
            if (rotSet[i]) part.xRot = rot[i];
            if (rotSet[i + 1]) part.yRot = rot[i + 1];
            if (rotSet[i + 2]) part.zRot = rot[i + 2];
            if (shiftSet[p]) part.y += shift[p];
            if (shiftZSet[p]) part.z += shiftZ[p];
        }
        if (partSet[HEAD]) m.hat.copyFrom(m.head);
        if (RigLayers.active()) {
            // rig P1: the stored hinge overrides (channel values, left mirror applied at set time) onto the parts;
            // PlayerModelRigMixin then copies them to the overlays, the parts' RigCubes draw them
            for (int p = BODY; p < N; p++) {
                if (HINGES.has(p)) RigLayers.writeHinges(HINGES, p, part(m, p), HINGE_SCRATCH);
            }
        }
    }

    private static ModelPart part(HumanoidModel<?> m, int p) {
        return switch (p) {
            case HEAD -> m.head;
            case BODY -> m.body;
            case RIGHT_ARM -> m.rightArm;
            case LEFT_ARM -> m.leftArm;
            case RIGHT_LEG -> m.rightLeg;
            default -> m.leftLeg;
        };
    }

    private static void write(HumanoidModel<?> m, LivingEntity e, boolean player, boolean slim, boolean posed) {
        if (writeFailed) return;
        try {
            if (pending) { // an earlier line never reached endPose: close it as it is
                pending = false;
                LINE.append("}\n");
                writer.append(LINE);
            }
            if (writer == null) {
                File dir = new File(Minecraft.getInstance().gameDirectory, "logs");
                Files.createDirectories(dir.toPath());
                writer = Files.newBufferedWriter(new File(dir, DUMP_FILE).toPath(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            StringBuilder b = LINE;
            b.setLength(0);
            b.append("{\"frame\": ").append(frame);
            b.append(", \"t\": ").append((System.nanoTime() - startNs) / 1_000_000.0);
            // smooth joints parts 5 and 6: last frame's rig counters (rebuilds, quads, ns inside the bent compile, seat splits)
            b.append(", \"rig_rebuilds\": ").append(RigMeshCounters.lastRebuilds());
            b.append(", \"rig_quads\": ").append(RigMeshCounters.lastQuads());
            b.append(", \"rig_ns\": ").append(RigMeshCounters.lastNanos());
            b.append(", \"seat_splits\": ").append(RigMeshCounters.lastSplits());
            b.append(", \"entity\": ");
            str(b, EntityType.getKey(e.getType()).toString());
            b.append(", \"id\": ").append(e.getId());
            b.append(", \"name\": ");
            str(b, e.getName().getString());
            b.append(", \"slim\": ").append(player && slim);
            b.append(", \"parts\": {");
            for (int p = 0; p < N; p++) {
                ModelPart part = part(m, p);
                if (p > 0) b.append(", ");
                b.append('"').append(PARTS[p]).append("\": [").append(part.xRot).append(", ").append(part.yRot)
                        .append(", ").append(part.zRot).append(']');
            }
            b.append("}, \"shift\": {\"right_arm\": ").append(posed && shiftSet[RIGHT_ARM] ? shift[RIGHT_ARM] : 0F)
                    .append(", \"left_arm\": ").append(posed && shiftSet[LEFT_ARM] ? shift[LEFT_ARM] : 0F).append('}');
            b.append(", \"hinges\": {");
            RigJoints joints = RigJointsReloader.current();
            boolean first = true;
            for (int p = 0; p < N; p++) {
                List<String> chain = joints.chains().get(PARTS[p]);
                if (chain == null || chain.isEmpty()) continue;
                if (!first) b.append(", ");
                first = false;
                b.append('"').append(PARTS[p]).append("\": [");
                float[] drawn = ((RigPart) (Object) part(m, p)).castlelib$hinges(); // the values the rig draws (as RigCube reads them), not the override table
                int count = Math.max(Math.min(chain.size(), MAX_HINGES), drawn == null ? 0 : drawn.length / 3); // the body draws more hinges than its one chain entry (the waist's spread)
                for (int h = 0; h < count; h++) {
                    if (h > 0) b.append(", ");
                    b.append('[');
                    for (int s = 0; s < 3; s++) {
                        if (s > 0) b.append(", ");
                        b.append(drawn != null && h * 3 + s < drawn.length ? drawn[h * 3 + s] : 0F);
                    }
                    b.append(']');
                }
                b.append(']');
            }
            b.append("}, \"collision_scale\": ").append(RigPose.lastCollisionScale(e));
            b.append(", \"collision_pair\": \"").append(RigPose.lastCollisionPair(e)).append('"');
            b.append(", \"collision_stage\": \"").append(RigPose.lastCollisionStage(e)).append('"'); // round 2 part C: which stage of the staged clamp ran
            // fix 2: the held items' boxes as drawn (root frame px; 12 floats each: centre, three half-edge vectors)
            float[][] boxes = RigPose.lastItemBoxes(e);
            b.append(", \"item_boxes\": {");
            for (int side = 0; side < 2; side++) {
                if (side > 0) b.append(", ");
                b.append(side == 0 ? "\"right\": [" : "\"left\": [");
                float[] f = boxes[side];
                for (int k = 0; k + 12 <= f.length; k += 12) {
                    if (k > 0) b.append(", ");
                    b.append('[');
                    for (int j = 0; j < 12; j++) {
                        if (j > 0) b.append(", ");
                        b.append(Math.round(f[k + j] * 1000F) / 1000F);
                    }
                    b.append(']');
                }
                b.append(']');
            }
            b.append('}');
            b.append(", \"source\": {");
            for (int p = 0; p < N; p++) {
                if (p > 0) b.append(", ");
                b.append('"').append(PARTS[p]).append("\": \"").append(posed && partSet[p] ? "castlelib" : "vanilla").append('"');
            }
            b.append('}');
            if (e == Minecraft.getInstance().player) {
                RigBaseState.appendDump(b, m); // PROVISIONAL(idle-is-the-base): the base pass's weights, rows, the bob vanilla added, the age, the arm yield
                // round 2 part C: the frame's partial tick and the entity's tickCount (the pass's clock is tick + partial), and every playing clip with its time and weights
                float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
                b.append(", \"partial\": ").append(partial).append(", \"tick\": ").append(e.tickCount)
                        .append(", \"look_pitch\": ").append(e.getViewXRot(partial));
                dev.movingcastle.castlelib.client.anim.AnimPlayer.appendDumpClips(b, e, e.tickCount + (double) partial);
            }
            pending = true; // closed by endPose (after the root and the waist follow), or by the next write
            pendingSlim = player && slim;
        } catch (IOException | RuntimeException ex) {
            fail(ex);
        }
    }

    private static boolean pending, pendingSlim;
    private static final org.joml.Matrix4f HAND_M = new org.joml.Matrix4f();
    private static final org.joml.Matrix4f ARM_M = new org.joml.Matrix4f();
    private static final org.joml.Vector3f PT = new org.joml.Vector3f();

    /** After the root and the waist follow of this entity's pass (RigPose, dump on): adds root, hand, attack_time, swing, closes the dump line. */
    public static void endPose(HumanoidModel<?> m, LivingEntity e) {
        if (!pending) return;
        pending = false;
        if (writer == null) return;
        try {
            StringBuilder b = LINE;
            if (e == Minecraft.getInstance().player) {
                // root: the six channels of the last pass as applied (RigPose.lastRoot: shift px, yaw/pitch/roll deg); the hip-pivot flag (POST_HIP) is not readable here
                float[] r = RigPose.lastRoot(e);
                b.append(", \"root\": {\"applied\": ").append(r != null);
                if (r != null) {
                    b.append(", \"shift_px\": [").append(r[0]).append(", ").append(r[1]).append(", ").append(r[2]).append(']');
                    b.append(", \"rot_deg\": [").append(r[3]).append(", ").append(r[4]).append(", ").append(r[5]).append(']');
                }
                b.append('}');
                // hand: per arm, "frame" = origin of RigPose.handFrame (px, relative to the frame translateToHand leaves; "bent" false = frame not available, origin 0),
                // "model" = the point 10 px along the arm in that hand frame, in model space (px, before the root; the arms as moved by the waist follow)
                b.append(", \"hand\": {");
                for (int side = 0; side < 2; side++) {
                    net.minecraft.world.entity.HumanoidArm arm = side == 0 ? net.minecraft.world.entity.HumanoidArm.RIGHT : net.minecraft.world.entity.HumanoidArm.LEFT;
                    ModelPart part = side == 0 ? m.rightArm : m.leftArm;
                    HAND_M.identity();
                    boolean bent = RigPose.handFrame(m, arm, HAND_M);
                    if (!bent) HAND_M.identity();
                    HAND_M.getTranslation(PT);
                    if (side > 0) b.append(", ");
                    b.append('"').append(side == 0 ? "right" : "left").append("\": {\"bent\": ").append(bent)
                            .append(", \"frame\": [").append(PT.x * 16F).append(", ").append(PT.y * 16F).append(", ").append(PT.z * 16F).append(']');
                    float slimShift = pendingSlim ? (side == 0 ? 0.5F : -0.5F) : 0F;
                    ARM_M.identity().translate((part.x + slimShift) / 16F, part.y / 16F, part.z / 16F);
                    if (part.xRot != 0F || part.yRot != 0F || part.zRot != 0F) ARM_M.rotateZYX(part.zRot, part.yRot, part.xRot);
                    ARM_M.mul(HAND_M);
                    PT.set(0F, 10F / 16F, 0F);
                    ARM_M.transformPosition(PT);
                    b.append(", \"model\": [").append(PT.x * 16F).append(", ").append(PT.y * 16F).append(", ").append(PT.z * 16F).append("]}");
                }
                b.append('}');
                // round 2 part C: the head's error from the world look (degrees pitch yaw roll; RigPose.faceError), then the soles after the whole pose
                double[] fe = RigPose.faceError();
                if (fe == null) b.append(", \"face_err\": null");
                else b.append(", \"face_err\": [").append(fe[0]).append(", ").append(fe[1]).append(", ").append(fe[2]).append(']');
                RigPose.appendHeadOffset(b);
                RigPose.appendSoles(b, m, e);
                b.append(", \"attack_time\": ").append(m.attackTime);
                b.append(", \"swing\": {\"time\": ").append(e.swingTime).append(", \"swinging\": ").append(e.swinging).append('}');
            }
            b.append("}\n");
            writer.append(b);
        } catch (IOException | RuntimeException ex) {
            fail(ex);
        }
    }

    private static void fail(Exception ex) {
        writeFailed = true;
        LOGGER.warn("[castlelib] rig dump: write failed, dump stopped ({})", ex.toString());
        closeDump();
    }

    private static void str(StringBuilder b, String s) {
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        b.append('"');
    }
}
