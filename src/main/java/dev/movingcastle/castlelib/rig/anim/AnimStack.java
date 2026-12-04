package dev.movingcastle.castlelib.rig.anim;

import net.minecraft.resources.ResourceLocation;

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
        final ResourceLocation groupId;
        double phase; // elapsed-equivalent, set by the client for distance and state clips
        double lastClipTime;
        /** Client data (the resolved clip, phase bookkeeping): the stack never reads it. */
        public Object client;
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

        private double blendInLen(int g) {
            return layer == AnimClipDef.Layer.TELL ? TELL_BLEND_IN : Math.max(def.blendIn(), floor(g));
        }

        private double blendOutLen(int g) {
            return Math.max(def.blendOut(), floor(g));
        }

        // lq-344 S3h: a held time (the own strike's contact waits for the server's landing). NaN holdClip = no hold.
        private double holdClip = Double.NaN, holdUntil, holdEnd = Double.NaN;

        /**
         * Holds the clip at {@code clipTime} (a TIME clip only): once its time reaches it, it stays there until
         * {@link #release} or {@code until} (absolute ticks, the clock {@code now} uses), whichever comes first; then time resumes from
         * {@code clipTime}, so the rest of the clip, its end and {@link #expired} shift by the time held. Distance and state clips ignore it.
         */
        public void holdAt(double clipTime, double until) {
            if (def.phase().kind() != AnimClipDef.PhaseKind.TIME || !(clipTime > startOffset)) return;
            holdClip = clipTime;
            holdUntil = until;
            holdEnd = Double.NaN;
        }

        /** Ends a hold at {@code now}; before the hold point is reached it cancels the hold (the clip never stops). */
        public void release(double now) {
            if (Double.isNaN(holdClip) || !Double.isNaN(holdEnd)) return;
            if (now < start + holdClip - startOffset) holdClip = Double.NaN;
            else holdEnd = now;
        }

        /** True while a hold has been set and has not ended (tests). */
        public boolean heldAt(double now) {
            return !Double.isNaN(holdClip) && now >= start + holdClip - startOffset && now < holdRelease();
        }

        private double holdRelease() {
            return Double.isNaN(holdEnd) ? holdUntil : Math.min(holdEnd, holdUntil);
        }

        /** Ticks the clip has waited at its hold by {@code now}: 0 with no hold (one comparison). */
        private double shift(double now) {
            if (Double.isNaN(holdClip)) return 0;
            double from = start + holdClip - startOffset;
            if (now <= from) return 0;
            double to = Math.min(now, holdRelease());
            return Math.max(0, to - from);
        }

        /** When the clip ends by itself (the blend out starts), or NaN when only a stop ends it. */
        double endAt(double now) {
            if (scrubbed() || holdFlag || def.loop() != AnimClipDef.Loop.NONE || def.phase().kind() != AnimClipDef.PhaseKind.TIME) return Double.NaN;
            return start + Math.max(0, def.length() - startOffset) + shift(now);
        }

        /** The clip clock at {@code now} (ticks into the clip, loop wrapped). */
        public double clipTime(double now) {
            if (scrubbed()) return scrub;
            double elapsed = def.phase().kind() == AnimClipDef.PhaseKind.TIME ? now - start + startOffset - shift(now) : phase + startOffset;
            return def.clipTime(elapsed);
        }

        /** Weight 0..1 of one group (a single {@code G_*} bit) at {@code now}: blends, stop, cut. 0 for a group not claimed. */
        public double weight(int g, double now) {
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
            double in = blendInLen(g);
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

    /**
     * lq-344 S3h: holds every live playback of the clip id whose hold point is still ahead ({@link Playback#holdAt}); the number
     * found. An older playback of the same id already past the point (the last strike's clip, cut and fading) is left alone: a
     * hold would pull its time back to the point.
     */
    public int hold(ResourceLocation id, double clipTime, double until, double now) {
        int k = 0;
        for (ArrayList<Playback> l : layers) {
            for (int i = 0; i < l.size(); i++) {
                Playback p = l.get(i);
                if (p.id.equals(id) && !p.stopped() && !p.expired(now) && now < p.start + clipTime - p.startOffset) {
                    p.holdAt(clipTime, until);
                    k++;
                }
            }
        }
        return k;
    }

    /** lq-344 S3h: releases the holds of the clip id at {@code now} ({@link Playback#release}). */
    public void release(ResourceLocation id, double now) {
        for (ArrayList<Playback> l : layers) {
            for (int i = 0; i < l.size(); i++) {
                Playback p = l.get(i);
                if (p.id.equals(id)) p.release(now);
            }
        }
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
