package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.client.anim.AnimClips;
import dev.movingcastle.castlelib.client.anim.LeanPoseWriter;
import dev.movingcastle.castlelib.client.anim.ResolvedClip;
import dev.movingcastle.castlelib.rig.RigEye;
import dev.movingcastle.castlelib.rig.RigLean;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * lq-440 E, canon T4 part A, PROVISIONAL(anatomical-lean) (USER docs/showcase/decisions.md:919-920, :1011-1013): on a steep look down a player's
 * body leans over, and everyone nearby sees it. The neck stops at 60 ({@link RigEye#NECK_STOP_DEG}); past it the legs, hips, spine, knee and root take
 * the rows of {@code canon/lean_standing.json} ({@link RigLean}; derived from CMU Graphics Lab Motion Capture Database subject 115) sampled at the
 * look pitch: the trunk turns 30 degrees at a straight-down look, of which the root takes 9.7 and the waist 20.3 through its three hinges, the knee
 * bends 1, the thigh tilts back, and the root shifts back 1.13 px with the feet planted.
 *
 * <p>How: a pose source of the rig ({@link RigPose#activate}), active only while a leaning player exists, writes the rows like a clip does
 * ({@link LeanPoseWriter}) at priority HIGH, so every clip and cast pose that comes after still wins its own channels. Third person and the own
 * body draw the same pose. The camera and the reach read the same rows through {@link RigLean#carryLean}, so they cannot drift from the drawn head.
 * The arms keep their world angle: {@link #arms} turns each back by the chest's turn ({@link RigLean#chestTurn}, the shoulder row's own value) after
 * the carry poses are written, so a free arm keeps hanging and a carried item keeps its place in the world.
 *
 * <p>{@link #apply} is called at the head of {@code RigPose.afterSetupAnimBody}, {@link #arms} right after the carry poses. Idle cost: one compare per
 * drawn player. Client thread only.
 */
public final class RigLookLean {
    private static final Object SOURCE = new Object();
    /** The ids of the players whose lean is posed now; the source is active while it is not empty. */
    private static final IntOpenHashSet LEANING = new IntOpenHashSet();
    private static boolean initialised;
    private static final double[] R = new double[9], RX = new double[9], OUT = new double[9];
    private static final float[] E = new float[3];
    /** The chest turn {@link #apply} found for the model now being posed, radians; {@link #arms} takes it. */
    private static double pending;

    private RigLookLean() {
    }

    /** Adds the pose listener and the leave/logout listeners. Idempotent. */
    public static synchronized void init() {
        if (initialised) return;
        initialised = true;
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, RigPoseEvent.class, RigLookLean::onPose);
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, e -> {
            if (!LEANING.isEmpty() && e.getLevel().isClientSide()) drop(e.getEntity().getId());
        });
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> {
            LEANING.clear();
            RigPose.deactivate(SOURCE);
        });
    }

    private static void drop(int id) {
        if (LEANING.remove(id) && LEANING.isEmpty()) RigPose.deactivate(SOURCE);
    }

    /** The number of players posed as leaning now (tests). */
    public static int leaningCount() {
        return LEANING.size();
    }

    /** Marks {@code entity} as leaning (or not) for this frame and keeps the pose source active while any player leans. {@code stack} is unused (the lean is rows now). */
    public static void apply(HumanoidModel<?> model, LivingEntity entity, float partial, com.mojang.blaze3d.vertex.PoseStack stack) {
        pending = 0.0;
        if (!(entity instanceof Player player) || !(model instanceof PlayerModel<?>)) {
            return;
        }
        float look = RigEye.leanLookDeg(player, partial);
        if (look <= 0F) {
            if (!LEANING.isEmpty()) drop(player.getId());
            return;
        }
        if (LEANING.add(player.getId()) && LEANING.size() == 1) RigPose.activate(SOURCE);
        pending = Math.toRadians(RigLean.chestTurn(look) * RigEye.leanScale(player));
    }

    private static void onPose(RigPoseEvent e) {
        if (LEANING.isEmpty() || e.firstPerson()) return;
        LivingEntity entity = e.entity();
        if (!(entity instanceof Player player) || !LEANING.contains(player.getId())) return;
        float look = RigEye.leanLookDeg(player, e.partialTick());
        if (look <= 0F) return;
        ResolvedClip.Entries en = AnimClips.resolved(RigLean.clip().def()).forHand(false);
        // PROVISIONAL(head-follows-look): the neck row is an offset on the look; the pitch the lean put on the root is added back (the engine takes the root out
        // of the head), so the head shows what it showed before: neck + waist + root rows against the world
        int pitch = RigPoseMath.rootIndex(dev.movingcastle.castlelib.rig.RigJoints.Channel.ROOT_PITCH);
        float pitchBefore = e.root(pitch);
        e.headAsOffset(true);
        try {
            LeanPoseWriter.write(e, en, look, RigEye.leanScale(player));
        } finally {
            e.headAsOffset(false);
        }
        // PROVISIONAL(idle-is-the-base): a set row at weight s keeps (1 - s) of what was below (the idle's root pitch): add back what the lean itself put on the root,
        // after - (1 - s) * before; with nothing below (before 0) that is today's after - before
        e.addHeadOffset((float) (e.root(pitch) - (1.0 - LeanPoseWriter.lastRootWeight()) * pitchBefore), 0F, 0F);
        e.rootPivotHip(true);
        lastLook = look;
        lastId = entity.getId();
    }

    private static float lastLook;
    private static int lastId = -1;

    /**
     * The {@code /castlelib anim layers} line of the lean for {@code entity} (look, chest turn, the eye the function gives and the eye the drawn head
     * gives, neck frame px y up and z forward; the harness check compares them), or null when it is not posed.
     */
    public static String describe(LivingEntity entity) {
        if (!(entity instanceof Player) || !leaning(entity.getId()) || lastId != entity.getId()) return null;
        float[] o = new float[3], drawn = new float[3];
        RigEye.offset(RigEye.neckFor(lastLook), 0F, lastLook, 1F, o);
        float fy = o[1] / RigEye.BLOCKS_PER_PX + RigEye.EYE_UP_PX, fz = o[2] / RigEye.BLOCKS_PER_PX;
        String eye = RigPose.drawnEyePx(entity, drawn) ? String.format(java.util.Locale.ROOT, " eye_fn=[%.3f %.3f] eye_drawn=[%.3f %.3f]", fy, fz, drawn[1], drawn[2]) : "";
        return String.format(java.util.Locale.ROOT, "look_lean (canon, not a clip)  look=%.2f chest=%.3f root=%.3f waist=%.3f%s", lastLook, RigLean.chestTurn(lastLook),
                RigLean.rootPitch(lastLook), RigLean.waistFlexion(lastLook), eye);
    }

    /** True while {@code id} is posed as leaning (the ground contact does not apply to the canon lean: its root shift keeps the feet planted). */
    public static boolean leaning(int id) {
        return !LEANING.isEmpty() && LEANING.contains(id);
    }

    /**
     * The arms under a lean: each is turned back by the chest's turn about its shoulder, so a free arm keeps hanging and a carried item keeps its
     * place in the world (a pole stays upright with its butt on the ground), as in the game's crouch, where the trunk tilts and the arms do not
     * follow it. Called after the carry and blocking poses are written. The shoulders themselves go with the trunk.
     */
    public static void arms(HumanoidModel<?> model) {
        double l = pending;
        pending = 0.0;
        if (l == 0.0) return;
        turn(model.rightArm, -l);
        turn(model.leftArm, -l);
        if (model instanceof PlayerModel<?> pm) {
            pm.rightSleeve.copyFrom(model.rightArm);
            pm.leftSleeve.copyFrom(model.leftArm);
        }
    }

    /** The part's rotation with a turn of {@code rad} about the model's x axis put in front of it: {@code Rx(rad) (Rz Ry Rx)}, written back as the part's angles. */
    public static void turn(ModelPart p, double rad) {
        RigWaistFollow.toMatrix(p.xRot, p.yRot, p.zRot, R);
        double c = Math.cos(rad), s = Math.sin(rad);
        RX[0] = 1; RX[1] = 0; RX[2] = 0;
        RX[3] = 0; RX[4] = c; RX[5] = -s;
        RX[6] = 0; RX[7] = s; RX[8] = c;
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) {
                OUT[r * 3 + k] = RX[r * 3] * R[k] + RX[r * 3 + 1] * R[3 + k] + RX[r * 3 + 2] * R[6 + k];
            }
        }
        RigWaistFollow.toEuler(OUT, p.xRot + rad, p.yRot, p.zRot, E);
        p.xRot = E[0];
        p.yRot = E[1];
        p.zRot = E[2];
    }
}
