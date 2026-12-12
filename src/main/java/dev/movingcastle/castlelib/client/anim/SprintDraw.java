package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.combat.posture.Posture;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;

/**
 * The sprint cycle as a canon motion, client (USER 2026-12-11: "Sprinting should use the held carry, modified for our own sprinting animation ..."):
 * while a player sprints on foot, upright, one looping clip of {@code rig/clips/locomotion/} drives the body, phased by the distance travelled
 * (the clip's {@code phase: distance}, one cycle per 2.64 blocks, so the feet stay planted at any speed). Written by tools/rig/gen_sprint_canon.py from
 * {@code docs/design/sprint-cycle-v1.json}. DECIDED(sprint-cycle-v1), USER 2026-12-11 "It passes (Recommended)".
 * <ul>
 *   <li>nothing posed in the main hand (no slice weapon): {@code sprint_unarmed}, the whole body;</li>
 *   <li>a slice weapon (sword, mace) with the guard down: its own clip ({@code sprint_sword}, {@code sprint_mace}), the whole body, the weapon arm = the
 *   stored carry plus a scaled swing; the slice's one-pose carry does not also hold ({@link #ownsCarry});</li>
 *   <li>a raised guard (high, low, point) while sprinting: {@code sprint_lower}, legs and root only, so the guard keeps the upper body
 *   (the builder's choice, DECIDED(sprint-cycle-v1), USER 2026-12-11 "It passes (Recommended)").</li>
 * </ul>
 * Started and stopped through the animation engine like the slice's posture layer ({@link SliceDraw#watch}), so the handovers to and from standing,
 * walking, the carry and the raised guard go through the engine's inertialized handover. Client thread only; an idle pack pays one
 * {@code isSprinting} read per watched body.
 */
public final class SprintDraw {
    /**
     * DECIDED(sprint-head-offset), USER 2026-12-11 "As filmed (Recommended)": the sprint clips' measured head offset on the look (our own view bob)
     * plays at full size; vanilla's View Bobbing option switches it off (the face then stays on the look).
     */
    public static boolean headOffset() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc == null || mc.options == null || mc.options.bobView().get();
    }

    /** True for a sprint clip's playback whose head offset is off (View Bobbing off): its head rows are skipped (the face stays on the look). */
    static boolean headOff(ResourceLocation id) {
        return id != null && "castlelib".equals(id.getNamespace()) && id.getPath().startsWith("locomotion/sprint_") && !headOffset();
    }

    /** Which clip a player gets (pure choice, tested). */
    public enum Which {
        NONE(null), UNARMED("sprint_unarmed"), SWORD("sprint_sword"), MACE("sprint_mace"), LOWER("sprint_lower");

        private final ResourceLocation id;

        Which(@Nullable String path) {
            this.id = path == null ? null : ResourceLocation.fromNamespaceAndPath("castlelib", "locomotion/" + path);
        }

        /** The clip id, null for NONE. */
        @Nullable
        public ResourceLocation id() {
            return id;
        }
    }

    private static final Int2ObjectOpenHashMap<Active> ACTIVE = new Int2ObjectOpenHashMap<>();

    private static final class Active {
        final LivingEntity entity;
        ResourceLocation clip;
        boolean started;

        Active(LivingEntity entity) {
            this.entity = entity;
        }
    }

    private SprintDraw() {
    }

    /**
     * The clip for a player (pure). {@code upright}: standing on foot (not crouching, crawling, swimming); {@code kind}: the weapon kind of the main-hand
     * item ({@code sword}, {@code mace}, another, or null); {@code kindHasSet}: the kind has a slice pose file; {@code raised}: the posture on record is not the carry.
     * A kind with a pose file but no sprint clip gets none (the slice's carry stays).
     */
    public static Which choose(boolean player, boolean sprinting, boolean upright, boolean riding, boolean sleeping, boolean gliding, boolean swimming,
                               boolean spinning, boolean usingMainHand, @Nullable String kind, boolean kindHasSet, boolean raised) {
        if (!player || !sprinting || !upright || riding || sleeping || gliding || swimming || spinning || usingMainHand) return Which.NONE;
        if (!kindHasSet) return Which.UNARMED;
        if (raised) return Which.LOWER;
        if ("sword".equals(kind)) return Which.SWORD;
        if ("mace".equals(kind)) return Which.MACE;
        return Which.NONE;
    }

    /** {@link #choose} for an entity holding {@code kind} in the main hand. */
    public static Which choose(LivingEntity e, @Nullable String kind) {
        if (!e.isSprinting() || !(e instanceof net.minecraft.world.entity.player.Player)) return Which.NONE;
        boolean hasSet = SliceDraw.set(kind) != null;
        Posture p = SliceDraw.postureOf(e.getId());
        return choose(true, true, e.getPose() == net.minecraft.world.entity.Pose.STANDING, e.isPassenger(), e.isSleeping(), e.isFallFlying(),
                e.isVisuallySwimming(), e.isAutoSpinAttack(),
                e.isUsingItem() && e.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND, kind, hasSet, hasSet && p != Posture.CARRY);
    }

    /**
     * True when the sprint clip holds the whole body with the carry (a slice weapon, guard down, sprinting): the slice's one-pose carry clip must not
     * also play ({@link SliceDraw#watch}). False when the clip is not loaded (a broken pack keeps the carry).
     */
    static boolean ownsCarry(LivingEntity e, @Nullable String kind) {
        Which w = choose(e, kind);
        return (w == Which.SWORD || w == Which.MACE) && AnimClips.get(w.id()) != null;
    }

    /** Called by the state watcher once per drawn body and view, next to {@link SliceDraw#watch}. Starts, swaps and stops the sprint clip. */
    static void watch(LivingEntity e, @Nullable String kind) {
        Active cur = ACTIVE.get(e.getId());
        ResourceLocation want = null;
        if (e.isSprinting()) {
            Which w = choose(e, kind);
            if (w != Which.NONE && AnimClips.get(w.id()) != null) want = w.id();
        }
        if (want == null) {
            if (cur != null) {
                if (cur.started) AnimPlayer.stop(e, cur.clip);
                ACTIVE.remove(e.getId());
            }
            return;
        }
        if (cur == null) {
            cur = new Active(e);
            ACTIVE.put(e.getId(), cur);
        }
        if (want.equals(cur.clip)) {
            // a blow or another clip took groups: play again for the groups no newer clip holds now (as the slice's posture layer does)
            if (cur.started && AnimPlayer.reclaimable(e, want) != 0) cur.started = AnimPlayer.start(e, want, 0, false, false, true);
            return;
        }
        if (cur.clip != null && cur.started) AnimPlayer.stop(e, cur.clip);
        cur.clip = want;
        cur.started = AnimPlayer.start(e, want, 0, false, false, true);
    }

    /** An entity left the level or the player logged out. */
    static void forget(int entityId) {
        Active a = ACTIVE.remove(entityId);
        if (a != null && a.started && a.clip != null) AnimPlayer.stop(a.entity, a.clip);
    }

    static void clear() {
        for (Active a : ACTIVE.values()) {
            if (a.started && a.clip != null) AnimPlayer.stop(a.entity, a.clip);
        }
        ACTIVE.clear();
    }

    /** Players with a sprint clip running (tests). */
    public static int tracked() {
        return ACTIVE.size();
    }
}
