package dev.movingcastle.castlelib.client.anim;

import dev.movingcastle.castlelib.anim.BindingTable;
import dev.movingcastle.castlelib.anim.BodyView;
import dev.movingcastle.castlelib.client.rig.PoseStates;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * The state watcher (lq-214 P1): state rows ({@code {"state": id, ...conditions, "clip": ...}}) end to end. Called from the rig
 * pose hooks ({@code RigPose.afterSetupAnimBody} for the third person, {@code ItemInHandRendererHandMixin}'s hand head for the first
 * person with or without a held item (lq-344), and {@code afterFirstPersonSetupAnim}) for each drawn player body, behind the
 * one static boolean {@link #ON}, which is false while the table has no state row: <b>an idle pack pays one boolean read</b>.
 * When on, a body is checked at most once per client tick and view (a primitive int-to-long map of the last tick); for each
 * state id with rows, while the state reads above 0 the best matching row's clip plays as a hold (not by signal), and when the
 * state falls to 0 or the winning row changes the old clip is stopped (blends out) and the new one started. A record per
 * entity exists only once a row first matched. Players only (humanoid mobs are part P4). Client thread only.
 */
public final class AnimStateRows {
    /** True while the compiled table has any state row; the pose hooks read only this. */
    public static boolean ON;

    private static BindingTable table = BindingTable.EMPTY;
    private static final Int2LongOpenHashMap LAST = new Int2LongOpenHashMap();
    private static final Int2ObjectOpenHashMap<Rec> RECS = new Int2ObjectOpenHashMap<>();
    private static boolean initialised;

    static {
        LAST.defaultReturnValue(Long.MIN_VALUE);
    }

    /** What the watcher is playing for one entity: the winning row per state id (table order) and whether its start was accepted. */
    private static final class Rec {
        final LivingEntity entity;
        final BindingTable.Row[] cur;
        final boolean[] started;

        Rec(LivingEntity entity, int n) {
            this.entity = entity;
            this.cur = new BindingTable.Row[n];
            this.started = new boolean[n];
        }
    }

    private AnimStateRows() {
    }

    /** Adds the leave and logout listeners (called from {@link AnimBuiltinStates#init()}). Idempotent. */
    static synchronized void init() {
        if (initialised) return;
        initialised = true;
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, e -> {
            if (ON && e.getLevel().isClientSide()) {
                int id = e.getEntity().getId();
                LAST.remove(id);
                RECS.remove(id);
                SliceDraw.forget(id);
                SprintDraw.forget(id);
                IdleDraw.forget(id);
            }
        });
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> {
            LAST.clear();
            RECS.clear();
            SliceDraw.clear();
            SprintDraw.clear();
            IdleDraw.clear();
        });
    }

    /** A new compiled table: stops what the old one started, forgets every record, sets {@link #ON}. */
    static void tableChanged(BindingTable t) {
        for (Rec r : RECS.values()) {
            for (int i = 0; i < r.cur.length; i++) {
                if (r.cur[i] != null && r.started[i]) AnimPlayer.stop(r.entity, r.cur[i].clip());
            }
        }
        RECS.clear();
        LAST.clear();
        table = t;
        ON = t.hasStateRows();
    }

    /** Debug (tests, commands): entities with a state clip started by a row. */
    public static int watchedEntities() {
        return RECS.size();
    }

    /**
     * Checks one drawn body. No-op for anything but a player and for a body already checked this tick in this view. The caller
     * guards with {@link #ON}.
     */
    public static void watch(LivingEntity e, boolean firstPerson, float partial) {
        if (!(e instanceof Player)) return;
        // the camera's own body is watched in its camera's view only: in first person its third-person draws (the inventory
        // preview, an own-body mod) would otherwise watch it in both views on one tick, and view-scoped rows (castle-lib-anim's
        // punch / punch_fp) would stop and start each other every tick (one record per entity)
        if (!firstPerson && e == net.minecraft.client.Minecraft.getInstance().getCameraEntity()
                && net.minecraft.client.Minecraft.getInstance().options.getCameraType().isFirstPerson()) return;
        long key = (e.level().getGameTime() << 1) | (firstPerson ? 1L : 0L);
        int id = e.getId();
        if (LAST.get(id) == key) return;
        LAST.put(id, key);
        BindingTable t = table;
        int n = t.stateIdCount();
        int pose = AnimBindings.poseOf(e);
        int view = firstPerson ? BindingTable.VIEW_FIRST : BindingTable.VIEW_THIRD;
        String kind = MovesetKinds.kindOf(e.getMainHandItem());
        boolean c80 = firstPerson && dev.movingcastle.castlelib.rig.anim.AnimBodyView.ownView() == dev.movingcastle.castlelib.rig.anim.AnimBodyView.OwnView.C80; // PROVISIONAL(c80-draft-guards)
        BodyView body = AnimBindings.bodyOf(e);
        Rec rec = RECS.get(id);
        SliceDraw.watch(e, kind); // combat slice part 2: the posture layer of a posture weapon (nothing for any other)
        SprintDraw.watch(e, kind); // the sprint cycle (DECIDED(sprint-cycle-v1), USER 2026-12-11 "It passes (Recommended)"): the whole body while sprinting
        IdleDraw.watch(e); // the standing idle (PROVISIONAL(stand-idle-v1)): the locomotion layer, under any posture clip
        for (int i = 0; i < n; i++) {
            BindingTable.Row win = null;
            if (PoseStates.value(t.stateId(i), e, partial) > 0F) win = BindingTable.pick(t.stateRowsAt(i), pose, view, kind, body);
            if (win != null && dev.movingcastle.castlelib.anim.C80DraftGuard.skips(win.clip(), firstPerson, c80)) win = null;
            if (win != null && SliceDraw.skipsDraft(win.clip(), kind)) win = null; // the slice draws the guard of these kinds
            BindingTable.Row cur = rec == null ? null : rec.cur[i];
            if (win == cur) {
                // something else ended it or took groups from it: play it again, but only for groups no newer clip holds now
                // (lq-344: a newer start, a strike, keeps its groups until it winds down; then the hold blends back in)
                if (win != null && rec.started[i] && AnimPlayer.reclaimable(e, win.clip()) != 0) {
                    rec.started[i] = AnimPlayer.start(e, win.clip(), 0, false, false, true);
                }
                continue;
            }
            if (cur != null && rec.started[i] && (win == null || !cur.clip().equals(win.clip()))) AnimPlayer.stop(e, cur.clip());
            if (win == null) {
                rec.cur[i] = null;
                rec.started[i] = false;
                continue;
            }
            if (rec == null) {
                rec = new Rec(e, n);
                RECS.put(id, rec);
            }
            rec.cur[i] = win;
            rec.started[i] = cur != null && rec.started[i] && cur.clip().equals(win.clip()) || AnimPlayer.start(e, win.clip(), 0, false, false, true);
        }
    }
}
