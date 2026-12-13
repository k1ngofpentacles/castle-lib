package dev.movingcastle.castlelib.rig.anim;

import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Animation batch 0 part B: one entity's layer stack, pure (no client class, headless-testable). Playbacks sit in five
 * layers ({@link AnimClipDef.Layer}: offset, tell, action, gesture, locomotion; {@code correct} is Castle Lib's own
 * limits and is not here). Time is a double in ticks that the caller supplies; nothing here reads a clock.
 *
 * <p>Rules (design castle-lib-animation-api "Conflicts" and castle-lib-anim-batch0 section 2): inside a layer the latest
 * start wins per joint group (an older playback is cut out of the groups the newer one claims, fading over the newer
 * one's blend-in); a playback started by a server signal is never cut by a client start (the client start loses those
 * groups); blend floors (arms 2 ticks, trunk 3, legs and root 4, head as the trunk) apply to blend-in and blend-out; a tell
 * blends in within 1 tick and out at the floor; a tell-layer start is refused unless it came by signal or is the local
 * player's predicted one; {@code hold}, scrub, stop with blend-out, expiry and a group gate (part D sets it).
 *
 * <p>Blend semantics (lane call, confirm): a {@code loop: none} clip plays at full weight to its length, then its last
 * values blend out over {@code max(blend_out, floor)} ticks. {@code distance} and {@code state} clips never end by
 * themselves (only a stop ends them).
 *
 * <p>Unfrozen before Castle Lib animation 1.0: names may change.
 */
public final class AnimStack {
    /** Blend floors in ticks per group (design: arms 2, trunk 3, legs and root 4); the head has no stated floor: as the trunk (GUESS). */
    public static final double FLOOR_ARMS = 2, FLOOR_TRUNK = 3, FLOOR_LEGS = 4, FLOOR_ROOT = 4, FLOOR_HEAD = 3;
    /** A tell blends in within this many ticks (design: an impact is a snap). */
    public static final double TELL_BLEND_IN = 1;
    /** The one global cap, in degrees, of an offset-layer delta on the groups the tell layer holds (spec: 5, GUESS). */
    public static final float OFFSET_CAP_DEG = 5F;

    private static volatile Predicate<ResourceLocation> gate = id -> true;

    /** True when the group gate lets {@code def} start (the master and group switches): tested before a start so a refused one leaves no record. */
    public static boolean gateAllows(AnimClipDef def) {
        ResourceLocation g = groupId(def.group());
        return g == null || gate.test(g);
    }

    /** {@link #gateAllows(AnimClipDef)} for a group id the caller parsed once (null: no group, allowed). Allocates nothing itself. */
    public static boolean gateAllowsGroup(ResourceLocation groupId) {
        return groupId == null || gate.test(groupId);
    }

    /** Part D sets this: a clip whose group id the predicate refuses does not start, and a playing one fades out. */
    public static void setGate(Predicate<ResourceLocation> g) {
        gate = g == null ? id -> true : g;
    }

    /** The namespace a clip's {@code group} gets when it names none (part D; Castle Lib's own groups are {@code castlelib:locomotion} ...). */
    public static final String GROUP_NAMESPACE = "castlelib";

    /** A clip's group string as an id: no namespace means {@code castlelib:<group>}; null when it is not a legal id. */
    public static ResourceLocation groupId(String group) {
        if (group == null) return null;
        return group.indexOf(':') >= 0 ? ResourceLocation.tryParse(group) : ResourceLocation.tryBuild(GROUP_NAMESPACE, group);
    }

    /** The blend floor in ticks for one group bit. */
    public static double floor(int groupBit) {
        switch (groupBit) {
            case AnimMask.G_MAIN_ARM:
            case AnimMask.G_OFF_ARM:
                return FLOOR_ARMS;
            case AnimMask.G_LEGS:
                return FLOOR_LEGS;
            case AnimMask.G_ROOT:
                return FLOOR_ROOT;
            case AnimMask.G_HEAD:
                return FLOOR_HEAD;
            default:
                return FLOOR_TRUNK;
        }
    }

    private static int slot(int groupBit) {
        return Integer.numberOfTrailingZeros(groupBit);
    }

    private static double smooth(double x) {
        double c = x < 0 ? 0 : x > 1 ? 1 : x;
        return c * c * (3 - 2 * c);
    }

    /** Receives the markers a playback's clock crossed. */
    public interface MarkerSink {
        void marker(Playback p, AnimClipDef.Marker m);
    }

    /** One clip playing on the entity. */
    public static final class Playback {
        public final ResourceLocation id;
        public final AnimClipDef def;
        public final AnimClipDef.Layer layer;
        public final boolean bySignal, predicted, leftHanded;
        final double start, startOffset;
        final boolean holdFlag;
        /** Groups the clip claims for this entity (rows outside the mask excluded). */
        public final int claimed;
        int lost;
        double stopAt = Double.NaN;
        double scrub = Double.NaN;
        final double[] cutAt = new double[6], cutLen = new double[6];
        /** True when this playback started over an older tell playback (playing, or stopped and still fading) that held a group of it: it then snaps in within {@link #TELL_BLEND_IN} whatever {@code tell_blend_in} says. */
        boolean overTell;
        final ResourceLocation groupId;
        double phase; // elapsed-equivalent, set by the client for distance and state clips
        double lastClipTime;
        /** Client data (the resolved clip, phase bookkeeping): the stack never reads it. */
        public Object client;
        /** PROVISIONAL(posture-swap-arm-rows): set by the client when this playback is the successor of a stand/move swap: the predecessor's un-stopped blend-in its key rows continue ({@link SliceSwap#keyRowWeight}); null for every other playback. */
        @Nullable
        public KeyCurve keyCurve;
        /**
         * PROVISIONAL(posture-swap-arm-rows): the curve {@link AnimStack#keyCurve} made from this playback's own blend-in when a swap took it as the first
         * predecessor of a chain; null for every other playback. With {@link #keyCurve} it says which playbacks of a layer belong to one swap chain (the client's
         * kept share per chain, {@link SliceSwap#keyRowWeight}); the curve holds no reference back, so nothing older is kept alive.
         */
        @Nullable
        public KeyCurve ownCurve;
        public double distancePx, lastX, lastZ;
        public boolean positionKnown;

        Playback(ResourceLocation id, AnimClipDef def, boolean leftHanded, double start, double startOffset, boolean bySignal,
                 boolean predicted, boolean hold) {
            this.id = id;
            this.def = def;
            this.layer = def.layer();
            this.leftHanded = leftHanded;
            this.start = start;
            this.startOffset = Math.max(0, startOffset);
            this.bySignal = bySignal;
            this.predicted = predicted;
            this.holdFlag = hold;
            this.claimed = AnimGroups.claimed(def, leftHanded);
            this.groupId = groupId(def.group());
            java.util.Arrays.fill(cutAt, Double.NaN);
            this.lastClipTime = this.startOffset > 0 ? this.startOffset : -1.0;
        }

        public boolean stopped() {
            return !Double.isNaN(stopAt);
        }

        public boolean scrubbed() {
            return !Double.isNaN(scrub);
        }

        /** Sets the elapsed-equivalent of a {@code distance} or {@code state} clip (clip ticks). */
        public void phase(double elapsedEquivalent) {
            this.phase = elapsedEquivalent;
        }

        public double blendInLen(int g) {
            // DECIDED(backstep-blend-in, USER 2026-12-12 "It passes"): a tell clip that says "tell_blend_in" keeps its own blend_in (the backstep's 4-tick lead-in) only for the blend from the stance (no older tell
            // playback held a group of it when it started); a tell cutting a tell (another dodge, the wall rule's restart) and every other tell snap in within 1 tick
            return layer == AnimClipDef.Layer.TELL ? (def.tellBlendIn() && !overTell ? Math.max(TELL_BLEND_IN, def.blendIn()) : TELL_BLEND_IN) : Math.max(def.blendIn(), floor(g));
        }

        public double blendOutLen(int g) {
            return Math.max(def.blendOut(), floor(g));
        }

        /** When the clip ends by itself (the blend out starts), or NaN when only a stop ends it. */
        double endAt(double now) {
            if (scrubbed() || holdFlag || def.loop() != AnimClipDef.Loop.NONE || def.phase().kind() != AnimClipDef.PhaseKind.TIME) return Double.NaN;
            return start + Math.max(0, def.length() - startOffset);
        }

        /** The clip clock at {@code now} (ticks into the clip, loop wrapped). */
        public double clipTime(double now) {
            if (scrubbed()) return scrub;
            double elapsed = def.phase().kind() == AnimClipDef.PhaseKind.TIME ? now - start + startOffset : phase + startOffset;
            return def.clipTime(elapsed);
        }

        /** Weight 0..1 of one group (a single {@code G_*} bit) at {@code now}: blends, stop, cut. 0 for a group not claimed. */
        public double weight(int g, double now) {
            return weight(g, now, true);
        }

        /**
         * PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: the weight of {@link #weight} without the blend in (1 from the
         * first moment after the start), still under the stop, end and cut fades. For the key rows of a posture swap's successor.
         */
        public double weightAtOnce(int g, double now) {
            return weight(g, now, false);
        }

        private double weight(int g, double now, boolean blendIn) {
            if ((claimed & g) == 0 || (lost & g) != 0) return 0;
            int s = slot(g);
            double t = now;
            double stopFade = 1;
            if (stopped() && now > stopAt) {
                t = stopAt;
                double len = blendOutLen(g);
                stopFade = len <= 0 ? 0 : 1 - smooth((now - stopAt) / len);
            }
            double dt = t - start;
            if (dt <= 0) return 0;
            double in = blendIn ? blendInLen(g) : 0;
            double w = dt >= in ? 1 : smooth(dt / in);
            double end = endAt(t);
            if (!Double.isNaN(end) && t > end) {
                double len = blendOutLen(g);
                w *= len <= 0 ? 0 : 1 - smooth((t - end) / len);
            }
            w *= stopFade;
            if (!Double.isNaN(cutAt[s]) && now > cutAt[s]) {
                double len = cutLen[s];
                w *= len <= 0 ? 0 : 1 - smooth((now - cutAt[s]) / len);
            }
            return w;
        }

        /** The groups still held at {@code now}: claimed, not lost, not cut out completely. */
        int live(double now) {
            int m = claimed & ~lost;
            for (int g = 1; g <= AnimMask.G_ROOT; g <<= 1) {
                if ((m & g) == 0) continue;
                int s = slot(g);
                if (!Double.isNaN(cutAt[s]) && now >= cutAt[s] + cutLen[s]) m &= ~g;
            }
            return m;
        }

        /** The groups this playback holds and is not giving up: claimed, not lost, no cut begun (fading or done). */
        int holding() {
            int m = claimed & ~lost;
            for (int g = 1; g <= AnimMask.G_ROOT; g <<= 1) {
                if ((m & g) != 0 && !Double.isNaN(cutAt[slot(g)])) m &= ~g;
            }
            return m;
        }

        /** True once the playback has nothing left to draw. */
        public boolean expired(double now) {
            int live = live(now);
            if (live == 0) return true;
            double longest = 0;
            for (int g = 1; g <= AnimMask.G_ROOT; g <<= 1) {
                if ((live & g) != 0) longest = Math.max(longest, blendOutLen(g));
            }
            if (stopped()) return now >= stopAt + longest;
            double end = endAt(now);
            return !Double.isNaN(end) && now >= end + longest;
        }

        /** Playing and not winding down: what {@link AnimStack#isBusy} counts. */
        boolean active(double now) {
            if (stopped()) return false;
            double end = endAt(now);
            return Double.isNaN(end) || now <= end;
        }

        /** The groups that currently have weight (above 0) in this playback. */
        public int weighted(double now) {
            int m = 0;
            for (int g = 1; g <= AnimMask.G_ROOT; g <<= 1) {
                if ((claimed & g) != 0 && weight(g, now) > 0) m |= g;
            }
            return m;
        }

        /**
         * Reports the markers the clock crossed since the last call ({@code prev < t <= cur}); a loop that wrapped reports
         * the tail and the head; a scrub backwards reports none. Allocation free.
         */
        public void markers(double clipTime, MarkerSink sink) {
            List<AnimClipDef.Marker> ms = def.markers();
            double prev = lastClipTime, cur = clipTime;
            lastClipTime = cur;
            if (ms.isEmpty()) return;
            if (cur >= prev) {
                for (int i = 0, n = ms.size(); i < n; i++) {
                    AnimClipDef.Marker m = ms.get(i);
                    if (m.t() > prev && m.t() <= cur) sink.marker(this, m);
                }
            } else if (def.loop() == AnimClipDef.Loop.LOOP && !scrubbed()) {
                for (int i = 0, n = ms.size(); i < n; i++) {
                    AnimClipDef.Marker m = ms.get(i);
                    if (m.t() > prev || m.t() <= cur) sink.marker(this, m);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private final ArrayList<Playback>[] layers = new ArrayList[AnimClipDef.Layer.values().length];

    public AnimStack() {
        for (int i = 0; i < layers.length; i++) layers[i] = new ArrayList<>(2);
    }

    public boolean isEmpty() {
        for (ArrayList<Playback> l : layers) if (!l.isEmpty()) return false;
        return true;
    }

    /** Playbacks in a layer, oldest first. */
    public int count(AnimClipDef.Layer layer) {
        return layers[layer.ordinal()].size();
    }

    public Playback get(AnimClipDef.Layer layer, int i) {
        return layers[layer.ordinal()].get(i);
    }

    /**
     * Starts a clip. Returns null when refused: a tell-layer clip that is neither {@code bySignal} nor {@code predicted}
     * (the caller says whether a predicted start may be accepted: local player only), or a clip whose group the gate
     * refuses. A playback whose groups all belong to a newer signal playback is returned but ends at the next update.
     */
    public Playback start(ResourceLocation id, AnimClipDef def, boolean leftHanded, double now, double startOffset,
                          boolean bySignal, boolean predicted, boolean hold) {
        if (def.layer() == AnimClipDef.Layer.TELL && !bySignal && !predicted) return null;
        Playback n = new Playback(id, def, leftHanded, now, startOffset, bySignal, predicted, hold);
        if (n.groupId != null && !gate.test(n.groupId)) return null;
        ArrayList<Playback> l = layers[def.layer().ordinal()];
        if (def.layer() == AnimClipDef.Layer.TELL && def.tellBlendIn()) {
            for (int i = 0; i < l.size(); i++) {
                Playback p = l.get(i);
                if (!p.expired(now) && (n.claimed & p.live(now)) != 0) { // an older tell still drawn counts, a stopped one still fading included
                    n.overTell = true;
                    break;
                }
            }
        }
        for (int i = 0; i < l.size(); i++) {
            Playback p = l.get(i);
            if (p.expired(now)) continue;
            int common = n.claimed & p.live(now);
            if (common == 0) continue;
            boolean holds = p.active(now); // a signal playback that is already winding down (stopped, past its end) holds nothing
            for (int g = 1; g <= AnimMask.G_ROOT; g <<= 1) {
                if ((common & g) == 0) continue;
                int s = slot(g);
                if (!Double.isNaN(p.cutAt[s])) continue; // already going out
                if (p.bySignal && !n.bySignal && holds) {
                    n.lost |= g; // the client start loses the groups a signal playback holds
                } else {
                    p.cutAt[s] = now;
                    p.cutLen[s] = n.blendInLen(g);
                }
            }
        }
        l.add(n);
        return n;
    }

    /** Stops a playback with its blend out. */
    public void stop(Playback p, double now) {
        if (!p.stopped()) p.stopAt = now;
    }

    /** Stops every playback of the clip id; the number stopped. */
    public int stop(ResourceLocation id, double now) {
        int k = 0;
        for (ArrayList<Playback> l : layers) {
            for (int i = 0; i < l.size(); i++) {
                Playback p = l.get(i);
                if (p.id.equals(id) && !p.stopped()) {
                    p.stopAt = now;
                    k++;
                }
            }
        }
        return k;
    }

    /** Stops every playback of a layer; the number stopped. */
    public int stopLayer(AnimClipDef.Layer layer, double now) {
        int k = 0;
        ArrayList<Playback> l = layers[layer.ordinal()];
        for (int i = 0; i < l.size(); i++) {
            Playback p = l.get(i);
            if (!p.stopped()) {
                p.stopAt = now;
                k++;
            }
        }
        return k;
    }

    /** True when a playback in the layer holds any group of {@code groupMask} (the {@code G_*} bits) and is not winding down. */
    public boolean isBusy(AnimClipDef.Layer layer, int groupMask, double now) {
        ArrayList<Playback> l = layers[layer.ordinal()];
        for (int i = 0; i < l.size(); i++) {
            Playback p = l.get(i);
            if (p.active(now) && (p.live(now) & groupMask) != 0) return true;
        }
        return false;
    }

    /**
     * The groups of {@code claimed} that a hold (a state row's clip {@code id} on {@code layer}) may take back at {@code now}:
     * held by no active playback of the id (one not stopped, not past its end, with no cut begun and not lost in the group),
     * and by no other active playback on the layer. 0 means leave it: a newer start that cut the hold, or a signal playback
     * the hold lost to, keeps its groups until it winds down, so a row never cuts the clip that cut it (lq-344,
     * castle-lib-anim's finding: the guard row restarted and cut every client-started strike one tick in). Allocation free.
     */
    public int reclaimable(ResourceLocation id, AnimClipDef.Layer layer, int claimed, double now) {
        ArrayList<Playback> l = layers[layer.ordinal()];
        int held = 0, busy = 0;
        for (int i = 0; i < l.size(); i++) {
            Playback p = l.get(i);
            if (!p.active(now)) continue;
            if (p.id.equals(id)) held |= p.holding();
            else busy |= p.holding();
        }
        return claimed & ~held & ~busy;
    }

    /**
     * PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: the key-row curve a stand/move swap's successor continues, the
     * predecessor's blend-in as if it had not been stopped: the newest playback of the clip id that is not stopped; for a successor itself, the curve it
     * continues (one immutable curve per chain, the first playback's, so nothing older is kept alive). Null when there is none to continue: no such playback, or
     * one that lost a group, has a cut begun or an end of its own (a blow cut it: the successor then keeps the engine's own handover). A held playback's curve is
     * already 1 (the drawn-whole case). Allocates one curve per qualifying swap, never per frame. A curve made from a playback's own blend-in is kept on it
     * ({@link Playback#ownCurve}, the same object on a second ask), so the client can tell the chain's writers (that playback and every successor carrying the
     * curve) from the layer's other writers.
     */
    @Nullable
    public KeyCurve keyCurve(ResourceLocation id, double now) {
        Playback found = null;
        for (ArrayList<Playback> l : layers) {
            for (int i = l.size() - 1; i >= 0 && found == null; i--) {
                Playback p = l.get(i);
                if (p.id.equals(id) && !p.stopped() && !p.expired(now)) found = p;
            }
            if (found != null) break;
        }
        if (found == null || (found.claimed & found.lost) != 0 || !Double.isNaN(found.endAt(now))) return null;
        for (int g = 1; g <= AnimMask.G_ROOT; g <<= 1) {
            if ((found.claimed & g) != 0 && !Double.isNaN(found.cutAt[slot(g)])) return null;
        }
        if (found.keyCurve != null) return found.keyCurve;
        if (found.ownCurve != null) return found.ownCurve;
        double[] in = new double[6];
        for (int g = 1; g <= AnimMask.G_ROOT; g <<= 1) in[slot(g)] = found.blendInLen(g);
        return found.ownCurve = new KeyCurve(found.start, in);
    }

    /**
     * PROVISIONAL(posture-swap-arm-rows), until the user sees a walking start on film: the blend-in of the first playback of a chain of stand/move swaps, as
     * if it had never been stopped: the share of the key rows the chain's writers (that playback and its successors) draw together through the swaps; the
     * layer's other writers (a carry still fading after a raise) keep their own share on top ({@link SliceSwap#keyRowWeight}).
     */
    public static final class KeyCurve {
        private final double start;
        private final double[] in;

        KeyCurve(double start, double[] in) {
            this.start = start;
            this.in = in;
        }

        /** The curve 0..1 of group {@code g} (a single {@code G_*} bit) at {@code now}: the un-stopped blend-in, 1 once it is complete. */
        public double at(int g, double now) {
            double dt = now - start;
            if (dt <= 0) return 0;
            double len = in[slot(g)];
            return dt >= len ? 1 : smooth(dt / len);
        }
    }

    /** True while a playback of the clip id plays or fades out. */
    public boolean isPlaying(ResourceLocation id, double now) {
        for (ArrayList<Playback> l : layers) {
            for (int i = 0; i < l.size(); i++) {
                Playback p = l.get(i);
                if (p.id.equals(id) && !p.expired(now)) return true;
            }
        }
        return false;
    }

    /** Freezes every playback of the clip id at {@code clipTick} until moved again or stopped; the number found. */
    public int scrub(ResourceLocation id, double clipTick) {
        int k = 0;
        for (ArrayList<Playback> l : layers) {
            for (int i = 0; i < l.size(); i++) {
                Playback p = l.get(i);
                if (p.id.equals(id) && !p.stopped()) {
                    p.scrub = Math.max(0, Math.min(p.def.length(), clipTick));
                    k++;
                }
            }
        }
        return k;
    }

    /**
     * M1: a number that changes when the group {@code groupBit} changes hands outside the tell layer: a playback starts claiming it
     * or leaves it, is stopped, cut out of it, or passes its end. A tell start or stop does not change it (an impact keeps its snap,
     * no inertialization). Allocation free; 0 when nothing holds the group.
     */
    public int signature(int groupBit, double now) {
        int s = slot(groupBit);
        int sig = 0;
        for (int li = 0; li < layers.length; li++) {
            if (li == AnimClipDef.Layer.TELL.ordinal()) continue;
            ArrayList<Playback> l = layers[li];
            for (int i = 0; i < l.size(); i++) {
                Playback p = l.get(i);
                if ((p.live(now) & groupBit) == 0) continue;
                // A playback that is fading out (stopped, past its end, or cut out of the group) leaves the sum at the moment the fade
                // begins, and that is the one handover. M1c: it used to flip a flag then and leave the sum again when the finished fade
                // dropped it, a second handover on a mix that was already at rest (the 0.9 degree second swing, M1b).
                if (p.stopped() || !Double.isNaN(p.cutAt[s])) continue;
                double end = p.endAt(now);
                if (!Double.isNaN(end) && now > end) continue;
                sig += (System.identityHashCode(p) | 8) * 0x9E3779B1;
            }
        }
        return sig;
    }

    /** M1: the decay length of a handover on a group: its blend floor or the longest blend of a clip holding it, whichever is longer. */
    public double handoverLength(int groupBit, double now) {
        double len = floor(groupBit);
        for (int li = 0; li < layers.length; li++) {
            if (li == AnimClipDef.Layer.TELL.ordinal()) continue;
            ArrayList<Playback> l = layers[li];
            for (int i = 0; i < l.size(); i++) {
                Playback p = l.get(i);
                if ((p.live(now) & groupBit) != 0) len = Math.max(len, Math.max(p.blendInLen(groupBit), p.blendOutLen(groupBit)));
            }
        }
        return len;
    }

    /** The groups the tell layer holds with weight above 0 at {@code now}. */
    public int tellHeld(double now) {
        ArrayList<Playback> l = layers[AnimClipDef.Layer.TELL.ordinal()];
        int m = 0;
        for (int i = 0; i < l.size(); i++) m |= l.get(i).weighted(now);
        return m;
    }

    /** An offset-layer delta (degrees) capped on a group the tell layer holds; a delta on a free group passes. */
    public static float capOffset(float deltaDeg, boolean tellHolds) {
        if (!tellHolds) return deltaDeg;
        return Math.max(-OFFSET_CAP_DEG, Math.min(OFFSET_CAP_DEG, deltaDeg));
    }

    /**
     * Drops expired playbacks and fades out the ones the group gate now refuses. Returns the playbacks left. Cheap: a pass
     * over a handful of objects; call it once per frame for an entity that has any.
     */
    public int update(double now) {
        int left = 0;
        Predicate<ResourceLocation> g = gate;
        for (ArrayList<Playback> l : layers) {
            for (int i = l.size() - 1; i >= 0; i--) {
                Playback p = l.get(i);
                if (!p.stopped() && p.groupId != null && !g.test(p.groupId)) p.stopAt = now;
                if (p.expired(now)) l.remove(i);
            }
            left += l.size();
        }
        return left;
    }

    /** Drops everything. */
    public void clear() {
        for (ArrayList<Playback> l : layers) l.clear();
    }
}
