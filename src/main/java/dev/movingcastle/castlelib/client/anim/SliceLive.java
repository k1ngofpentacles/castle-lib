package dev.movingcastle.castlelib.client.anim;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.movingcastle.castlelib.rig.anim.AnimStack;
import dev.movingcastle.castlelib.rig.anim.AnimClipDef;
import dev.movingcastle.castlelib.rig.anim.HeadKeys;
import dev.movingcastle.castlelib.rig.anim.LiveHeadBlend;
import dev.movingcastle.castlelib.rig.anim.SliceLiveMath;
import dev.movingcastle.castlelib.rig.anim.SliceSwap;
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
 * freshly sampled row array to {@link #apply} before it writes it to the pose: the eight channels are replaced by the blend of the key set at the drawn
 * look; every other row, the layering, the masks, the handover between clips and the anti-clipping guard are the engine's, untouched.
 * <ul>
 *   <li>Posture clip: the look's yaw against the body (head yaw minus body yaw; a left-handed player's mirrored: yaw + is toward the weapon side) and pitch
 *   (+ down) are the DRAWN ones, with no smoothing; the head yaw as the view being drawn draws it (the own view: the camera yaw) and the chest turn beyond the
 *   posture's own stance subtracted ({@link SliceKeyTurn}; PROVISIONAL(own-view-key-yaw), PROVISIONAL(keys-beyond-stance), until the four fast looks down
 *   and the backstep are filmed again) (DECIDED(look-follows-at-once, USER 2026-12-12, Follow the head at once)); the key set is picked by the
 *   state (a helmet worn, as the guard's head-growth test; for High, standing or moving, as the posture's mask is), and {@link HeadKeys.Blender} gives the
 *   rows. The arithmetic is {@link LiveHeadBlend}.</li>
 *   <li>A switch (helmet on or off, standing to moving, the left-hander toggle) is inertialized: the difference of the old output and the new rows decays
 *   with the quintic of {@code AnimInertia} over {@link #SWITCH_TICKS}, from the offset's own velocity.</li>
 *   <li>A blow from a held pose: at the click ({@link #captureBlowStart}) the live output is kept; the blow clip's arm rows then start from it, not from the
 *   stored pose ({@link SliceLiveMath#blowRow}: the clip's own ease from the stored start to the contact, so the contact is reached exactly).</li>
 * </ul>
 * Idle cost: nothing runs unless a bound clip plays. Client thread only.
 */
public final class SliceLive {
    private static final Logger LOGGER = LoggerFactory.getLogger("castlelib");
    static final ResourceLocation KEYS_FILE = ResourceLocation.fromNamespaceAndPath("castlelib", "rig/slice_keys/head_keys.json");

    /** PROVISIONAL(head-keys-switch-length): the ticks a set switch (helmet, standing to moving) takes to settle; the posture clips' own blend is 4. */
    public static final double SWITCH_TICKS = LiveHeadBlend.SWITCH_TICKS;
    /** A state not updated for this many ticks is stale: it restarts at the blend, no switch offset, no blow start from it. */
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
        final LiveHeadBlend live = new LiveHeadBlend();
        final float[] blowStart = new float[HeadKeys.N];
        String poseKey = "";
        @Nullable
        Binding blowFor;
        /** PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: the last stand/move swap (its successor's set steers the blend from the swap's frame; a one-shot key-row curve for the playback it starts). */
        final dev.movingcastle.castlelib.rig.anim.SliceSwap.Ticket<Binding> swap = new dev.movingcastle.castlelib.rig.anim.SliceSwap.Ticket<>();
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

    /**
     * PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: {@link SliceDraw} swaps a stopped posture playback for {@code next}
     * (null: not a stand/move swap, or the posture ends). The old playback keeps stepping the live blend for a few ticks, so it steps it with {@code next}'s
     * set (the set switch runs from the swap's frame); {@code curve} (the old playback's un-stopped blend-in, {@link AnimStack#keyCurve}; null: none to
     * continue): the playback that starts for {@code next} next takes it once ({@link #takeCurve}) and writes its eight key rows on it
     * ({@link SliceSwap#keyRowWeight}), the old one's doubled fade (stop x cut) would otherwise sag the arm. When the posture ends or lowers inside the 4-tick
     * set switch ({@code next} null) the steer is dropped: the still-fading old playback steps the blend with its own set again, so the switch runs back
     * toward the old set while both fade (continuous, the live blend inertializes it).
     */
    static void noteSwap(LivingEntity e, @Nullable Binding next, @Nullable AnimStack.KeyCurve curve) {
        State s = STATES.get(e.getId());
        if (s == null) {
            if (next == null) return;
            STATES.put(e.getId(), s = new State());
        }
        s.swap.note(next, curve);
    }

    /** Called by {@link AnimPlayer#start} for the new playback of bound {@code b}: the swap's key-row curve once, for the playback the swap started; else null. */
    @Nullable
    static AnimStack.KeyCurve takeCurve(LivingEntity e, Binding b) {
        if (STATES.isEmpty()) return null;
        State s = STATES.get(e.getId());
        return s == null ? null : s.swap.take(b);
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
     * {@code now}: render time in ticks; {@code ct}: the clip time; {@code fp}: the first-person hand pass; {@code turn}: the chest turn beyond the posture's
     * own stance in this pass (degrees, {@link SliceKeyTurn#extra}, PROVISIONAL(keys-beyond-stance)).
     */
    static void apply(LivingEntity e, Binding b, float[] scratch, float partial, double now, double ct, boolean leftHanded, boolean fp, double turn) {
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
        if (now < s.live.now() - 1.0E-9 || (s.live.hasOut() && now - s.live.now() > STALE_TICKS)) { // time went backwards (a new world), or a gap: start again at the blend
            s.live.clear();
            s.blowFor = null;
        }
        // the DRAWN look: the arm follows the head at once (DECIDED(look-follows-at-once, USER 2026-12-12, Follow the head at once)), the head as THIS view draws
        // it (PROVISIONAL(own-view-key-yaw): the own body's head at the camera yaw, OwnBodyDraw.headYaw, the renderer's own call; every other view the yHeadRot
        // lerp), less the chest turn beyond the posture's own stance (PROVISIONAL(keys-beyond-stance)); both until the four fast looks down and the backstep
        // are filmed again
        float bodyYaw = Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot);
        float headYaw = dev.movingcastle.castlelib.client.rig.OwnBodyDraw.headYaw(e, partial, Mth.rotLerp(partial, e.yHeadRotO, e.yHeadRot));
        double lookYaw = SliceKeyTurn.keyYaw(headYaw, bodyYaw, turn);
        float lookPitch = Mth.lerp(partial, e.xRotO, e.getXRot());
        // stepped once per frame and view: a second pass of the same view reuses the output; another view of the same frame (F5, a mirror) is stepped at its own
        // look. A hand pass after the world pass drew the weapon arm on the own body (a map or a mod's arm in the other hand) draws no weapon arm: it keeps the
        // body's rows, so a blow clicked after this frame starts from the arm on the screen (captureBlowStart); with no own body drawn (plain first person, a
        // cancelled draw) or the weapon hand left to the hand pass, the hand pass IS the drawn arm and reads its own look as before
        boolean keepDrawn = fp && dev.movingcastle.castlelib.client.rig.OwnBodyHands.bodyDrewArm(e, net.minecraft.world.InteractionHand.MAIN_HAND);
        if (s.live.needsStep(now, lookYaw, lookPitch, keepDrawn)) step(e, b, s, k, now, leftHanded, lookYaw, lookPitch);
        if (!s.live.hasOut()) return;
        float[] out = s.live.out();
        for (int c = 0; c < b.rowOf().length; c++) {
            int r = b.rowOf()[c];
            if (r >= 0) scratch[c] = out[r];
        }
    }

    private static void step(LivingEntity e, Binding b, State s, HeadKeys k, double now, boolean leftHanded, double lookYaw, float lookPitch) {
        Binding sb = dev.movingcastle.castlelib.rig.anim.SliceSwap.steer(b.blow() ? null : s.swap.succ(), b); // PROVISIONAL(posture-swap-arm-rows): after a swap the new set steers from the swap's frame, not when the old playback expires
        HeadKeys.KeySet set = k.set(sb.poseKey(), setName(sb.high(), sb.standing(), helmet(e)));
        if (set == null) {
            s.live.clear();
            return;
        }
        s.live.step(set, leftHanded, lookYaw, lookPitch, now);
        s.poseKey = sb.poseKey();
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
        if (b == null || !s.live.hasOut() || !s.poseKey.equals(kind + "_" + fromPosture) || Math.abs(e.tickCount - s.live.now()) > STALE_TICKS) {
            s.blowFor = null;
            return;
        }
        System.arraycopy(s.live.out(), 0, s.blowStart, 0, HeadKeys.N);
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
