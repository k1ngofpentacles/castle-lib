package dev.movingcastle.castlelib.client.rig;

import dev.movingcastle.castlelib.CastleLib;
import dev.movingcastle.castlelib.physiology.BodyBand;
import dev.movingcastle.castlelib.rig.BandPose;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * Rig P4c: the body-state band offsets (design castle-lib-elbows 5b), a {@link PoseModifier} registered at priority
 * {@link #PRIORITY} (after the default 0 of other mods' modifiers, so the band is added on top of what they did; the
 * self-collision clamp still runs after it). Offsets are added with {@code PoseView.add}, never set, so a drum or a wand pose
 * keeps its own angles. Players only (a mob has no entry in {@link BodyBand}). FRESH with no flags: one map lookup and return.
 * Data: {@link BandPose} files, published by {@link BandPoseReloader}. Render thread only.
 */
public final class BandPoseModifier implements PoseModifier {
    /** After other mods' modifiers (default priority 0): the band offsets stack on their result. */
    public static final int PRIORITY = 100;
    public static final ResourceLocation STATE = ResourceLocation.fromNamespaceAndPath(CastleLib.MODID, "band");
    private static final BandPoseModifier INSTANCE = new BandPoseModifier();
    private static volatile BandPose.Table table;
    private static final double[] CUR = new double[BandPose.E_SIZE], PREV = new double[BandPose.E_SIZE], OUT = new double[BandPose.E_SIZE];

    private BandPoseModifier() {
    }

    public static void register() {
        PoseStates.register(STATE, (e, pt) -> BodyBand.band(BodyBand.of(e.getId())) / 4.0F);
        PoseModifiers.register(PRIORITY, INSTANCE);
        table(); // read the bundled files now (client setup), never on the render thread's first banded frame
    }

    public static BandPose.Table table() {
        BandPose.Table t = table;
        if (t == null) {
            t = BandPose.loadBundled();
            table = t;
        }
        return t;
    }

    static void publish(BandPose.Table t) {
        table = t;
    }

    /**
     * The blended offsets of one entity into {@code out}; false (out untouched) when the entity has no band and no flag
     * and no blend is running. {@code seconds} drives the waves (pure).
     */
    static boolean evaluate(int entityId, double seconds, long nowNanos, double[] out) {
        BodyBand.Stamp s = BodyBand.stamp(entityId);
        if (s == null) return false;
        double w = BandPose.blend(nowNanos, s.changedNanos());
        if (s.current() == 0 && w >= 1.0) return false;
        BandPose.Table t = table();
        java.util.Arrays.fill(CUR, 0.0);
        t.eval(s.current(), seconds, CUR);
        if (w < 1.0) {
            java.util.Arrays.fill(PREV, 0.0);
            t.eval(s.previous(), seconds, PREV);
            BandPose.lerp(PREV, CUR, w, out);
        } else {
            System.arraycopy(CUR, 0, out, 0, BandPose.E_SIZE);
        }
        return true;
    }

    @Override
    public void apply(HumanoidModel<?> model, LivingEntity e, PoseView v) {
        if (!(e instanceof Player)) return;
        double seconds = v.ageInTicks() / 20.0 + (e.getId() & 255) * 0.37;
        if (!evaluate(e.getId(), seconds, System.nanoTime(), OUT)) return;
        double[] o = OUT;
        add(v, "shoulder", "flexion", "main", o[BandPose.E_MAIN_FLEX]);
        add(v, "shoulder", "flexion", "off", o[BandPose.E_OFF_FLEX]);
        add(v, "shoulder", "abduction", "main", o[BandPose.E_MAIN_ABD]);
        add(v, "shoulder", "abduction", "off", o[BandPose.E_OFF_ABD]);
        add(v, "elbow", "flexion", "both", o[BandPose.E_ELBOW] + o[BandPose.E_TREMOR]);
        add(v, "wrist", "flexion", "both", o[BandPose.E_TREMOR]);
        add(v, "neck", "flexion", null, o[BandPose.E_HEAD]);
        add(v, "waist", "flexion", null, o[BandPose.E_WAIST]);
        add(v, "shoulder", "elevation", "both", o[BandPose.E_SHOULDER]);
    }

    private static void add(PoseView v, String joint, String axis, String side, double deg) {
        if (deg != 0.0) v.add(joint, axis, side, deg);
    }
}
