package dev.movingcastle.castlelib.client.anim;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.AnimInertia;
import dev.movingcastle.castlelib.rig.anim.HeadKeys;
import dev.movingcastle.castlelib.rig.anim.LookSpring;
import dev.movingcastle.castlelib.rig.anim.SliceLiveMath;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.Reader;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The held poses' head keys at draw time (combat slice; PROVISIONAL(head-keys-v3); canon motions 3.1), client. How the keys enter the posture clip: a
 * <b>live-row override of the clip</b>. The posture clip (and the blow clips that start from a held pose) carries the eight weapon-arm rows as ordinary
 * channels ({@link dev.movingcastle.castlelib.rig.anim.SliceSet#postureClip(String, boolean, boolean)}, stored values), and {@link AnimPlayer#play} hands the
 * freshly sampled row array to {@link #apply} before it writes it to the pose: the eight channels are replaced by the blend of the key set at the sprung
 * look; every other row, the layering, the masks, the handover between clips and the anti-clipping guard are the engine's, untouched.
 * <ul>
 *   <li>Posture clip: the look's yaw against the body (head yaw minus body yaw; a left-handed player's mirrored: yaw + is toward the weapon side) and pitch
 *   (+ down) go through one {@link LookSpring} each (half-life from the data file, stepped on render time), the key set is picked by the state (a helmet
 *   worn, as the guard's head-growth test; for High, standing or moving, as the posture's mask is), and {@link HeadKeys.Blender} gives the rows.</li>
 *   <li>A set switch (helmet on or off, standing to moving) is inertialized: the difference of the old output and the new set's rows decays with the
 *   quintic of {@link AnimInertia} from the old output's velocity, over {@link #SWITCH_TICKS}.</li>
 *   <li>A blow from a held pose: at the click ({@link #captureBlowStart}) the live output is kept; the blow clip's arm rows then start from it, not from the
 *   stored pose ({@link SliceLiveMath#blowRow}: the clip's own ease from the stored start to the contact, so the contact is reached exactly).</li>
 * </ul>
 * Idle cost: nothing runs unless a bound clip plays. Client thread only.
 */
public final class SliceLive {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    static final ResourceLocation KEYS_FILE = ResourceLocation.fromNamespaceAndPath("castlelib", "rig/slice_keys/head_keys.json");

    /** PROVISIONAL(head-keys-switch-length): the ticks a set switch (helmet, standing to moving) takes to settle; the posture clips' own blend is 4. */
    public static final double SWITCH_TICKS = 4.0;
    /** A state not updated for this many ticks is stale: its springs restart at their goal, no switch offset, no blow start from it. */
    static final double STALE_TICKS = 10.0;

    private static volatile HeadKeys keys;
    private static final Map<ResourceLocation, Binding> BINDINGS = new HashMap<>();
    private static final Int2ObjectOpenHashMap<State> STATES = new Int2ObjectOpenHashMap<>();

    private SliceLive() {
    }

    /** What a bound clip is: a posture clip ({@code high} stands or moves) or a blow clip (its start rows, its contact time and arm ease). */
    public record Binding(boolean blow, String poseKey, boolean high, boolean standing, int[] rowOf, float[] start, double tContact, AnimClipDef.Ease ease) {
    }

    private static final class State {
        final LookSpring yaw = new LookSpring(), pitch = new LookSpring();
        final HeadKeys.Blender blender = new HeadKeys.Blender();
        final float[] raw = new float[HeadKeys.N], out = new float[HeadKeys.N], last = new float[HeadKeys.N];
        final float[] blowStart = new float[HeadKeys.N];
        final double[] x0 = new double[HeadKeys.N], v0 = new double[HeadKeys.N], vel = new double[HeadKeys.N];
        HeadKeys.KeySet set;
        String poseKey = "";
        double now = Double.NEGATIVE_INFINITY, lastNow;
        boolean hasOut, decaying;
        double switchAt;
        @Nullable
        Binding blowFor;
    }

    // ---- data ----

    /** Installs the keys (a reload, or a test); null clears them. The clips of the slice are rebuilt. */
    public static void install(@Nullable HeadKeys next) {
        keys = next;
        STATES.clear();
        SliceDraw.refresh();
    }

    @Nullable
    public static HeadKeys keys() {
        return keys;
    }

    /** True when keys exist for held pose {@code kind_posture} ({@code sword_high}, {@code mace_carry}, ...): the clips are then built live. */
    public static boolean available(String kind, String posture) {
        HeadKeys k = keys;
        return k != null && k.hasPose(kind + "_" + posture);
    }

    static void bind(ResourceLocation id, @Nullable Binding b) {
        if (b != null) BINDINGS.put(id, b);
    }

    @Nullable
    static Binding bindingOf(ResourceLocation id) {
        return BINDINGS.isEmpty() ? null : BINDINGS.get(id);
    }

    static Binding postureBinding(AnimClipDef def, String kind, String posture, boolean standing) {
        return new Binding(false, kind + "_" + posture, posture.equals("high"), standing, SliceLiveMath.rowMap(def), null, 0, AnimClipDef.Ease.LINEAR);
    }

    static Binding blowBinding(AnimClipDef def, String kind, String posture, float[] startRows, double tContact, AnimClipDef.Ease ease) {
        return new Binding(true, kind + "_" + posture, posture.equals("high"), false, SliceLiveMath.rowMap(def), startRows, tContact, ease);
    }

    static void clearBindings() {
        BINDINGS.clear();
    }

    static void forget(int entityId) {
        STATES.remove(entityId);
    }

    static void clear() {
        STATES.clear();
    }

    // ---- per frame ----

    /** True when a helmet is worn (the guard's head-growth test: an armour item in the head slot). */
    static boolean helmet(LivingEntity e) {
        return e.getItemBySlot(EquipmentSlot.HEAD).getItem() instanceof ArmorItem a && a.getEquipmentSlot() == EquipmentSlot.HEAD;
    }

    /** The key-set name of a held pose by state. Pure. */
    public static String setName(boolean high, boolean standing, boolean helmet) {
        return high ? (standing ? "standing_" : "moving_") + (helmet ? "helm" : "bare") : (helmet ? "helm" : "bare");
    }

    /**
     * Called by {@link AnimPlayer#play} right after a bound clip is sampled: replaces its arm rows in {@code scratch} (indexed by the clip's channels).
     * {@code now}: render time in ticks; {@code ct}: the clip time.
     */
    static void apply(LivingEntity e, Binding b, float[] scratch, float partial, double now, double ct, boolean leftHanded) {
        if (b.blow()) {
            State s = STATES.get(e.getId());
            if (s == null || s.blowFor != b) return;
            for (int c = 0; c < b.rowOf().length; c++) {
                int r = b.rowOf()[c];
                if (r >= 0) scratch[c] = SliceLiveMath.blowRow(scratch[c], b.start()[r], s.blowStart[r], ct, b.tContact(), b.ease());
            }
            return;
        }
        HeadKeys k = keys;
        if (k == null) return;
        State s = STATES.get(e.getId());
        if (s == null) STATES.put(e.getId(), s = new State());
        if (now < s.now - 1.0E-9 || (s.hasOut && now - s.now > STALE_TICKS)) { // time went backwards (a new world), or a gap: start again at the goal
            s.yaw.clear();
            s.pitch.clear();
            s.hasOut = false;
            s.decaying = false;
            s.blowFor = null;
            s.now = Double.NEGATIVE_INFINITY;
        }
        if (now > s.now + 1.0E-9) step(e, b, s, k, partial, now, leftHanded);
        if (!s.hasOut) return;
        for (int c = 0; c < b.rowOf().length; c++) {
            int r = b.rowOf()[c];
            if (r >= 0) scratch[c] = s.out[r];
        }
    }

    private static void step(LivingEntity e, Binding b, State s, HeadKeys k, float partial, double now, boolean leftHanded) {
        HeadKeys.KeySet set = k.set(b.poseKey(), setName(b.high(), b.standing(), helmet(e)));
        if (set == null) {
            s.hasOut = false;
            return;
        }
        float lookYaw = Mth.wrapDegrees(Mth.rotLerp(partial, e.yHeadRotO, e.yHeadRot) - Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot));
        float lookPitch = Mth.lerp(partial, e.xRotO, e.getXRot());
        double dt = s.yaw.live() ? now - s.now : 0;
        double yaw = s.yaw.step(HeadKeys.gridYaw(lookYaw, leftHanded), dt, k.lookSpringHalfLifeTicks);
        double pitch = s.pitch.step(lookPitch, dt, k.lookSpringHalfLifeTicks);
        s.blender.blend(set, yaw, pitch, s.raw);
        boolean switched = s.hasOut && s.set != set;
        double d = now - s.now;
        if (s.hasOut) System.arraycopy(s.out, 0, s.last, 0, HeadKeys.N); // the previous frame's output
        if (switched) { // inertialized handover: the old output, with its velocity, decays into the new set's rows
            for (int i = 0; i < HeadKeys.N; i++) {
                s.x0[i] = s.last[i] - s.raw[i];
                s.v0[i] = s.vel[i];
            }
            s.decaying = true;
            s.switchAt = now;
        }
        s.set = set;
        s.poseKey = b.poseKey();
        double u = now - s.switchAt;
        if (s.decaying && u >= SWITCH_TICKS) s.decaying = false;
        for (int i = 0; i < HeadKeys.N; i++) {
            double off = s.decaying ? AnimInertia.offset(s.x0[i], s.v0[i], 0, SWITCH_TICKS, u) : 0;
            s.out[i] = (float) (s.raw[i] + off);
            if (s.hasOut && d > 1.0E-6) s.vel[i] = (s.out[i] - s.last[i]) / d;
        }
        s.lastNow = s.now;
        s.now = now;
        s.hasOut = true;
    }

    // ---- a blow from a held pose ----

    /**
     * The click: keeps the live arm of {@code entity} as the start of the blow clip {@code clip} when it has one (a bound blow clip, and the live output of the held pose
     * {@code kind_fromPosture} is fresh); otherwise the blow starts from the stored pose, as before.
     */
    static void captureBlowStart(LivingEntity e, String kind, String fromPosture, ResourceLocation clip) {
        State s = STATES.get(e.getId());
        Binding b = bindingOf(clip);
        if (s == null) return;
        if (b == null || !s.hasOut || !s.poseKey.equals(kind + "_" + fromPosture) || Math.abs(e.tickCount - s.now) > STALE_TICKS) {
            s.blowFor = null;
            return;
        }
        System.arraycopy(s.out, 0, s.blowStart, 0, HeadKeys.N);
        s.blowFor = b;
    }

    // ---- reload ----

    /** Reload listener for {@code assets/castlelib/rig/slice_keys/head_keys.json}; registered after the slice poses. */
    public static final class Reloader extends SimplePreparableReloadListener<Optional<HeadKeys>> {
        @Override
        protected Optional<HeadKeys> prepare(ResourceManager manager, ProfilerFiller profiler) {
            Optional<Resource> r = manager.getResource(KEYS_FILE);
            if (r.isEmpty()) return Optional.empty();
            try (Reader reader = r.get().openAsReader()) {
                JsonObject o = JsonParser.parseReader(reader).getAsJsonObject();
                return Optional.of(HeadKeys.parse(o));
            } catch (Exception ex) {
                LOGGER.warn("[castlelib] slice head keys {} skipped ({})", KEYS_FILE, ex.toString());
                return Optional.empty();
            }
        }

        @Override
        protected void apply(Optional<HeadKeys> next, ResourceManager manager, ProfilerFiller profiler) {
            install(next.orElse(null));
            LOGGER.info("[castlelib] slice head keys: {} keys", next.map(HeadKeys::keyCount).orElse(0));
        }
    }
}
